package self.twilight.game;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Real client connection to a NebulaRPG server.
 *
 * <p>Flow: TCP connect, read the server hello, check the version, send login with the
 * Supabase access token, wait for login_ok, then keep the connection open with a small
 * ping heartbeat. The same protocol is used for public servers and the local dev server.</p>
 */
public final class MultiplayerClient {
    public enum State { DISCONNECTED, CONNECTING, CONNECTED }

    private static final int CONNECT_TIMEOUT_MS = 4000;
    private static final int HELLO_TIMEOUT_MS = 4000;
    private static final int LOGIN_TIMEOUT_MS = 20000;
    private static final long PING_INTERVAL_MS = 15000L;

    private final String clientVersion;

    private volatile State state = State.DISCONNECTED;
    private volatile String errorMessage;
    private volatile String serverLabel;
    private volatile boolean closing;
    private volatile long lastPongAt;
    private volatile boolean adminAccess;
    private volatile String serverRole;
    private volatile String connectedHost;
    private volatile int connectedPort;
    private final AtomicReference<List<AdminPlayer>> adminPlayers = new AtomicReference<>(List.of());
    private final ConcurrentLinkedQueue<String> adminMessages = new ConcurrentLinkedQueue<>();
    private volatile long adminPlayersVersion;

    private Socket socket;
    private BufferedReader input;
    private BufferedWriter output;
    private Thread readerThread;
    private Thread pingThread;

    public MultiplayerClient(String clientVersion) {
        this.clientVersion = clientVersion;
    }

    public State state() {
        return state;
    }

    public boolean isConnected() {
        return state == State.CONNECTED;
    }

    public boolean isConnecting() {
        return state == State.CONNECTING;
    }

    public String errorMessage() {
        return errorMessage;
    }

    public String serverLabel() {
        return serverLabel;
    }

    public long lastPongAt() {
        return lastPongAt;
    }

    /** True only when the server sent a permissions packet granting admin access. */
    public boolean hasAdminAccess() {
        return adminAccess;
    }

    public String serverRole() {
        return serverRole;
    }

    /** One online player from the server's admin_players answer. */
    public static final class AdminPlayer {
        public final String userId;
        public final String email;
        public final String role;
        public final boolean self;

        AdminPlayer(String userId, String email, String role, boolean self) {
            this.userId = userId;
            this.email = email;
            this.role = role;
            this.self = self;
        }
    }

    public List<AdminPlayer> adminPlayers() {
        return adminPlayers.get();
    }

    public long adminPlayersVersion() {
        return adminPlayersVersion;
    }

    /** Returns the next admin command reply, or null when there is none. */
    public String pollAdminMessage() {
        return adminMessages.poll();
    }

    public boolean requestAdminPlayers() {
        return sendSafe("{\"type\":\"admin_players\"}");
    }

    public boolean adminBan(String userId, long lengthSeconds) {
        return sendAdmin("admin_ban", "\"user_id\":" + quote(userId)
                + ",\"length_seconds\":" + Math.max(0L, lengthSeconds));
    }

    public boolean adminUnban(String userId) {
        return sendAdmin("admin_unban", "\"user_id\":" + quote(userId));
    }

    public boolean adminMute(String userId, long lengthSeconds) {
        return sendAdmin("admin_mute", "\"user_id\":" + quote(userId)
                + ",\"length_seconds\":" + Math.max(0L, lengthSeconds));
    }

    public boolean adminUnmute(String userId) {
        return sendAdmin("admin_unmute", "\"user_id\":" + quote(userId));
    }

    public boolean adminSetRole(String userId, String role) {
        return sendAdmin("admin_set_role", "\"user_id\":" + quote(userId)
                + ",\"role\":" + quote(role));
    }

    public boolean adminCredits(String userId, long amount) {
        return sendAdmin("admin_credits", "\"user_id\":" + quote(userId)
                + ",\"amount\":" + amount);
    }

    public boolean adminInventorySet(String userId, String item, long count) {
        return sendAdmin("admin_inventory_set", "\"user_id\":" + quote(userId)
                + ",\"item\":" + quote(item) + ",\"count\":" + count);
    }

    public boolean adminStatSet(String userId, String name, long value) {
        return sendAdmin("admin_stat_set", "\"user_id\":" + quote(userId)
                + ",\"name\":" + quote(name) + ",\"value\":" + value);
    }

    public boolean adminCurrencySet(String userId, String name, long value) {
        return sendAdmin("admin_currency_set", "\"user_id\":" + quote(userId)
                + ",\"name\":" + quote(name) + ",\"value\":" + value);
    }

    public boolean adminCosmeticUnlock(String userId, String id) {
        return sendAdmin("admin_cosmetic_unlock", "\"user_id\":" + quote(userId)
                + ",\"id\":" + quote(id));
    }

    private boolean sendAdmin(String type, String fieldsJson) {
        String line = "{\"type\":" + quote(type)
                + (fieldsJson == null || fieldsJson.isBlank() ? "" : "," + fieldsJson) + "}";
        return sendSafe(line);
    }

    private boolean sendSafe(String line) {
        try {
            send(line);
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    /**
     * Connects and logs in to the server. Blocks the calling thread until the handshake
     * finishes. Returns true when login_ok arrived and the connection is live.
     */
    public boolean connectBlocking(String host, int port, String accessToken, String label) {
        disconnect();
        serverLabel = label;
        errorMessage = null;
        adminAccess = false;
        serverRole = null;
        resetAdminState();
        closing = false;
        state = State.CONNECTING;

        Socket s = new Socket();
        try {
            synchronized (this) {
                if (closing) {
                    closeQuietly(s);
                    state = State.DISCONNECTED;
                    return false;
                }
                socket = s;
            }
            s.connect(new InetSocketAddress(host, port), CONNECT_TIMEOUT_MS);
            s.setSoTimeout(HELLO_TIMEOUT_MS);
            BufferedReader in = new BufferedReader(
                    new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));
            BufferedWriter out = new BufferedWriter(
                    new OutputStreamWriter(s.getOutputStream(), StandardCharsets.UTF_8));

            String hello = in.readLine();
            if (hello == null) throw new IOException("The server closed the connection.");
            try {
                ServerVersion.checkHello(hello, clientVersion);
            } catch (ServerVersion.MismatchException e) {
                return fail(s, e.playerMessage());
            }

            sendLine(out, "{\"type\":\"login\",\"version\":" + quote(clientVersion)
                    + ",\"accessToken\":" + quote(accessToken) + "}");
            s.setSoTimeout(LOGIN_TIMEOUT_MS);
            String reply = in.readLine();
            if (reply == null) throw new IOException("The server closed the connection.");
            String type = jsonString(reply, "type");
            if ("error".equals(type)) {
                String msg = jsonString(reply, "message");
                return fail(s, msg == null || msg.isBlank() ? "The server refused the login." : msg);
            }
            if (!"login_ok".equals(type)) {
                return fail(s, "Unexpected answer from the server.");
            }

            s.setSoTimeout(0);
            synchronized (this) {
                if (closing) {
                    closeQuietly(s);
                    socket = null;
                    state = State.DISCONNECTED;
                    return false;
                }
                input = in;
                output = out;
                connectedHost = host;
                connectedPort = port;
                state = State.CONNECTED;
            }
            lastPongAt = System.currentTimeMillis();
            startReader(s, in);
            startPing();
            return true;
        } catch (SocketTimeoutException e) {
            return fail(s, closing ? null : "The server took too long to answer.");
        } catch (IOException e) {
            return fail(s, closing ? null : connectErrorMessage(e, host, port));
        } catch (Exception e) {
            return fail(s, closing ? null : "Could not connect to the server.");
        }
    }

    private static String connectErrorMessage(IOException e, String host, int port) {
        String m = e.getMessage();
        if (m != null && (m.toLowerCase().contains("refused") || m.toLowerCase().contains("connect"))) {
            return "Could not connect to the server.";
        }
        if (e instanceof java.net.UnknownHostException) return "Could not find the server address.";
        return "Could not connect to the server.";
    }

    private synchronized boolean fail(Socket s, String message) {
        closeQuietly(s);
        if (!closing) {
            errorMessage = message == null ? "Could not connect to the server." : message;
        }
        state = State.DISCONNECTED;
        closeCurrent();
        return false;
    }

    /** Closes the current connection. Safe to call from any thread. */
    public synchronized void disconnect() {
        closing = true;
        adminAccess = false;
        serverRole = null;
        resetAdminState();
        closeCurrent();
        state = State.DISCONNECTED;
    }

    private void resetAdminState() {
        adminPlayers.set(List.of());
        adminMessages.clear();
        adminPlayersVersion = 0;
    }

    private synchronized void closeCurrent() {
        closeQuietly(socket);
        socket = null;
        input = null;
        output = null;
    }

    public void shutdown() {
        disconnect();
    }

    private void startReader(Socket s, BufferedReader in) {
        Thread t = new Thread(() -> {
            try {
                String line;
                while (!closing && (line = in.readLine()) != null) {
                    if (line.isBlank()) continue;
                    String type = jsonString(line, "type");
                    if ("pong".equals(type)) {
                        lastPongAt = System.currentTimeMillis();
                    } else if ("permissions".equals(type)) {
                        adminAccess = jsonBoolean(line, "admin");
                        String r = jsonString(line, "role");
                        if (r != null) serverRole = r;
                    } else if ("admin_players".equals(type)) {
                        adminPlayers.set(parseAdminPlayers(line));
                        adminPlayersVersion++;
                    } else if ("ok".equals(type)) {
                        adminMessages.add(formatAdminOk(line));
                    } else if ("error".equals(type)) {
                        String msg = jsonString(line, "message");
                        if (jsonBoolean(line, "fatal")) {
                            closeWithError(s, msg == null || msg.isBlank()
                                    ? "You were disconnected by the server." : msg);
                            return;
                        }
                        adminMessages.add("Error: " + (msg == null || msg.isBlank()
                                ? "The server refused the command." : msg));
                    } else if ("credits".equals(type)) {
                        // Credits update from the server; nothing to draw yet.
                    }
                }
                if (!closing) closeWithError(s, "Connection to the server was closed.");
            } catch (IOException e) {
                if (!closing) closeWithError(s, "Connection to the server was lost.");
            }
        }, "NebulaNetReader");
        t.setDaemon(true);
        readerThread = t;
        t.start();
    }

    private synchronized void closeWithError(Socket s, String message) {
        if (closing) return;
        closing = true;
        errorMessage = message;
        adminAccess = false;
        serverRole = null;
        resetAdminState();
        state = State.DISCONNECTED;
        closeQuietly(s);
        if (socket == s) {
            socket = null;
            input = null;
            output = null;
        }
    }

    private void startPing() {
        Thread t = new Thread(() -> {
            try {
                while (!closing) {
                    Thread.sleep(PING_INTERVAL_MS);
                    if (closing || state != State.CONNECTED) return;
                    try {
                        send("{\"type\":\"ping\"}");
                    } catch (IOException e) {
                        Socket s = socket;
                        if (s != null) closeWithError(s, "Connection to the server was lost.");
                        return;
                    }
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }, "NebulaNetPing");
        t.setDaemon(true);
        pingThread = t;
        t.start();
    }

    private synchronized void send(String line) throws IOException {
        if (state != State.CONNECTED || output == null) throw new IOException("Not connected.");
        sendLine(output, line);
    }

    private static void sendLine(BufferedWriter out, String line) throws IOException {
        out.write(line);
        out.write('\n');
        out.flush();
    }

    private static void closeQuietly(Socket s) {
        if (s == null) return;
        try {
            s.close();
        } catch (IOException ignored) {
        }
    }

    // ---------------------------------------------------------------- Admin replies

    private static List<AdminPlayer> parseAdminPlayers(String line) {
        List<AdminPlayer> out = new ArrayList<>();
        int key = line.indexOf("\"players\"");
        if (key < 0) return out;
        int p = skipWhitespace(line, key + 9);
        if (p >= line.length() || line.charAt(p) != ':') return out;
        p = skipWhitespace(line, p + 1);
        if (p >= line.length() || line.charAt(p) != '[') return out;
        p++;
        while (p < line.length()) {
            p = skipWhitespace(line, p);
            if (p >= line.length()) break;
            char c = line.charAt(p);
            if (c == ']') break;
            if (c != '{') {
                p++;
                continue;
            }
            int start = p;
            int depth = 0;
            boolean inString = false;
            boolean escaped = false;
            for (; p < line.length(); p++) {
                char ch = line.charAt(p);
                if (inString) {
                    if (escaped) escaped = false;
                    else if (ch == '\\') escaped = true;
                    else if (ch == '"') inString = false;
                } else if (ch == '"') {
                    inString = true;
                } else if (ch == '{') {
                    depth++;
                } else if (ch == '}') {
                    depth--;
                    if (depth == 0) {
                        p++;
                        break;
                    }
                }
            }
            String obj = line.substring(start, Math.min(p, line.length()));
            String id = jsonString(obj, "user_id");
            if (id == null) continue;
            String em = jsonString(obj, "email");
            String ro = jsonString(obj, "role");
            out.add(new AdminPlayer(id, em == null ? "" : em, ro == null ? "player" : ro,
                    jsonBoolean(obj, "self")));
        }
        return out;
    }

    private static String formatAdminOk(String line) {
        String action = jsonString(line, "action");
        if (action == null) return "Command done.";
        String target = jsonString(line, "user_id");
        if (target == null) target = "player";
        return switch (action) {
            case "admin_ban" -> "Banned " + target + durationSuffix(line) + ".";
            case "admin_unban" -> "Unbanned " + target + ".";
            case "admin_mute" -> "Muted " + target + durationSuffix(line) + ".";
            case "admin_unmute" -> "Unmuted " + target + ".";
            case "admin_set_role" -> "Role of " + target + " changed to "
                    + jsonString(line, "role") + ".";
            case "admin_credits" -> "Credits of " + target + " changed by "
                    + jsonValueText(line, "amount") + " to " + jsonValueText(line, "credits") + ".";
            case "admin_inventory_set" -> "Inventory of " + target + ": "
                    + jsonString(line, "item") + " = " + jsonValueText(line, "count") + ".";
            case "admin_stat_set" -> "Stat of " + target + ": "
                    + jsonString(line, "name") + " = " + jsonValueText(line, "value") + ".";
            case "admin_currency_set" -> "Currency of " + target + ": "
                    + jsonString(line, "name") + " = " + jsonValueText(line, "value") + ".";
            case "admin_cosmetic_unlock" -> "Cosmetic " + jsonString(line, "id")
                    + " unlocked for " + target + ".";
            default -> "Command done: " + action + ".";
        };
    }

    private static String durationSuffix(String line) {
        String length = jsonValueText(line, "length_seconds");
        if (length == null || "null".equals(length) || "0".equals(length)) return " permanently";
        return " for " + length + " seconds";
    }

    private static String jsonValueText(String json, String key) {
        if (json == null) return null;
        String needle = "\"" + key + "\"";
        int i = json.indexOf(needle);
        if (i < 0) return null;
        int p = skipWhitespace(json, i + needle.length());
        if (p >= json.length() || json.charAt(p) != ':') return null;
        p = skipWhitespace(json, p + 1);
        if (p >= json.length()) return null;
        if (json.charAt(p) == '"') return jsonString(json, key);
        int start = p;
        while (p < json.length()) {
            char c = json.charAt(p);
            if (c == ',' || c == '}' || c == ']' || c == ' ' || c == '\t' || c == '\n' || c == '\r') break;
            p++;
        }
        return p > start ? json.substring(start, p) : null;
    }

    // ---------------------------------------------------------------- JSON helpers

    private static String quote(String s) {
        if (s == null) return "\"\"";
        StringBuilder b = new StringBuilder("\"");
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"' -> b.append("\\\"");
                case '\\' -> b.append("\\\\");
                case '\n' -> b.append("\\n");
                case '\r' -> b.append("\\r");
                case '\t' -> b.append("\\t");
                default -> {
                    if (c < 0x20) b.append(String.format("\\u%04x", (int) c));
                    else b.append(c);
                }
            }
        }
        return b.append('"').toString();
    }

    private static boolean jsonBoolean(String json, String key) {
        if (json == null) return false;
        String needle = "\"" + key + "\"";
        int i = json.indexOf(needle);
        if (i < 0) return false;
        int p = skipWhitespace(json, i + needle.length());
        if (p >= json.length() || json.charAt(p) != ':') return false;
        p = skipWhitespace(json, p + 1);
        return json.startsWith("true", p);
    }

    /** Reads a top-level or nested string value for key from a flat JSON line. */
    private static String jsonString(String json, String key) {
        if (json == null) return null;
        String needle = "\"" + key + "\"";
        int from = 0;
        while (true) {
            int i = json.indexOf(needle, from);
            if (i < 0) return null;
            from = i + needle.length();
            int p = skipWhitespace(json, from);
            if (p >= json.length() || json.charAt(p) != ':') continue;
            p = skipWhitespace(json, p + 1);
            if (p >= json.length() || json.charAt(p) != '"') continue;
            StringBuilder b = new StringBuilder();
            for (int j = p + 1; j < json.length(); j++) {
                char c = json.charAt(j);
                if (c == '"') return b.toString();
                if (c != '\\') {
                    b.append(c);
                    continue;
                }
                if (j + 1 >= json.length()) return null;
                char n = json.charAt(++j);
                switch (n) {
                    case '"' -> b.append('"');
                    case '\\' -> b.append('\\');
                    case '/' -> b.append('/');
                    case 'b' -> b.append('\b');
                    case 'f' -> b.append('\f');
                    case 'n' -> b.append('\n');
                    case 'r' -> b.append('\r');
                    case 't' -> b.append('\t');
                    case 'u' -> {
                        if (j + 4 >= json.length()) return null;
                        try {
                            b.append((char) Integer.parseInt(json.substring(j + 1, j + 5), 16));
                        } catch (NumberFormatException e) {
                            return null;
                        }
                        j += 4;
                    }
                    default -> {
                        return null;
                    }
                }
            }
            return null;
        }
    }

    private static int skipWhitespace(String s, int i) {
        while (i < s.length()) {
            char c = s.charAt(i);
            if (c == ' ' || c == '\t' || c == '\n' || c == '\r') i++;
            else break;
        }
        return i;
    }
}
