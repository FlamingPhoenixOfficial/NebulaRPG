package self.twilight.game;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Loads the public server list from Supabase and probes each server live.
 *
 * <p>Rate limiting: the Supabase REST list is cached in memory and on disk for 60 seconds.
 * A manual refresh calls Supabase at most once every 10 seconds; between calls only the live
 * server pings are repeated. The list request uses only the public publishable key.</p>
 */
public final class ServerList {
    public static final String SUPABASE_URL = "https://yuaswfcsoyuakkjstutk.supabase.co";
    public static final String PUBLISHABLE_KEY = "sb_publishable_RaV__CUpClzlcQXYEdSYFQ_Z6NLRHDk";

    private static final String SELECT = "id,slug,name,host,port,players,max_players";
    private static final long LIST_TTL_MS = 60_000L;
    private static final long MANUAL_COOLDOWN_MS = 10_000L;
    private static final long PROBE_TTL_MS = 15_000L;
    private static final int PING_TIMEOUT_MS = 2500;
    private static final Path CACHE_FILE =
            Path.of(System.getProperty("user.home"), ".nebulapg", "servers-cache.json");

    /** One server row from the Supabase servers table. */
    public static final class ServerInfo {
        public final long id;
        public final String slug;
        public final String name;
        public final String host;
        public final int port;
        public final int players;
        public final int maxPlayers;

        ServerInfo(long id, String slug, String name, String host, int port, int players, int maxPlayers) {
            this.id = id;
            this.slug = slug;
            this.name = name;
            this.host = host;
            this.port = port;
            this.players = players;
            this.maxPlayers = maxPlayers;
        }
    }

    /** A listed server plus its live probe result. online is null while a probe is running. */
    public static final class Entry {
        public final ServerInfo info;
        public volatile Boolean online;
        public volatile int pingMs = -1;
        public volatile String versionIssue;

        Entry(ServerInfo info) {
            this.info = info;
        }
    }

    private final String clientVersion;
    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();
    private final ExecutorService worker =
            Executors.newSingleThreadExecutor(r -> daemonThread(r, "NebulaServerList"));
    private final ExecutorService prober =
            Executors.newVirtualThreadPerTaskExecutor();
    private final AtomicBoolean refreshing = new AtomicBoolean(false);

    private volatile List<Entry> entries = List.of();
    private volatile long lastAttemptAt = 0L;
    private volatile long lastProbeAt = 0L;
    private volatile int probeSeq = 0;
    private volatile String notice = null;
    private volatile String loadError = null;

    public ServerList(String clientVersion) {
        this.clientVersion = clientVersion;
        loadCache();
    }

    private static Thread daemonThread(Runnable r, String name) {
        Thread t = new Thread(r, name);
        t.setDaemon(true);
        return t;
    }

    public List<Entry> entries() {
        return entries;
    }

    public boolean isRefreshing() {
        return refreshing.get();
    }

    /** Error text for the last failed Supabase fetch, or null. */
    public String loadError() {
        return loadError;
    }

    /** Returns and clears the most recent status notice for the UI. */
    public String consumeNotice() {
        String n = notice;
        notice = null;
        return n;
    }

    /** Called when the Server List screen opens. Uses the cache when it is fresh. */
    public void ensureFresh() {
        refresh(false);
    }

    /**
     * Refreshes the list and pings every server.
     *
     * @param manual true when the player pressed Refresh; respects a short cooldown so a
     *               repeated click cannot flood Supabase.
     */
    public void refresh(boolean manual) {
        if (!refreshing.compareAndSet(false, true)) {
            if (manual) notice = "Server list is already updating.";
            return;
        }
        long now = System.currentTimeMillis();
        boolean doFetch;
        String extraNotice = null;
        if (manual) {
            if (lastAttemptAt == 0L || now - lastAttemptAt >= MANUAL_COOLDOWN_MS) {
                doFetch = true;
            } else {
                doFetch = false;
                long waitSec = Math.max(1L, (MANUAL_COOLDOWN_MS - (now - lastAttemptAt) + 999L) / 1000L);
                extraNotice = "Refreshed recently. Try again in " + waitSec + " s.";
            }
        } else {
            doFetch = lastAttemptAt == 0L || now - lastAttemptAt >= LIST_TTL_MS;
            if (!doFetch && now - lastProbeAt < PROBE_TTL_MS) {
                refreshing.set(false);
                return;
            }
        }
        final boolean fetch = doFetch;
        final String immediateNotice = extraNotice;
        worker.submit(() -> {
            try {
                boolean fetchOk = true;
                if (fetch) fetchOk = fetchServers();
                if (!entries.isEmpty()) probeAll();
                lastProbeAt = System.currentTimeMillis();
                if (immediateNotice != null) {
                    notice = immediateNotice;
                } else if (manual) {
                    if (fetch) {
                        notice = fetchOk
                                ? "Server list updated."
                                : "Could not reach the server list service. Showing saved servers.";
                    } else {
                        notice = "Server status updated.";
                    }
                } else if (fetch && !fetchOk) {
                    notice = "Could not reach the server list service. Showing saved servers.";
                }
            } finally {
                refreshing.set(false);
            }
        });
    }

    private boolean fetchServers() {
        lastAttemptAt = System.currentTimeMillis();
        try {
            String url = SUPABASE_URL + "/rest/v1/servers?select=" + SELECT
                    + "&enabled=eq.true&order=sort_order.asc,id.asc";
            HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(8))
                    .header("apikey", PUBLISHABLE_KEY)
                    .header("Authorization", "Bearer " + PUBLISHABLE_KEY)
                    .header("Accept", "application/json")
                    .GET()
                    .build();
            HttpResponse<String> response = http.send(request,
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() != 200) {
                throw new IOException("HTTP " + response.statusCode());
            }
            Object root = new JsonParser(response.body()).parseValue();
            List<Entry> parsed = parseServerArray(root);
            entries = Collections.unmodifiableList(parsed);
            loadError = null;
            lastAttemptAt = System.currentTimeMillis();
            saveCache(lastAttemptAt, parsed);
            return true;
        } catch (Exception e) {
            loadError = "Could not load server list. Showing saved servers.";
            if (entries.isEmpty()) loadError = "Could not load server list.";
            return false;
        }
    }

    private void probeAll() {
        int seq = ++probeSeq;
        List<Entry> list = entries;
        for (Entry e : list) {
            e.online = null;
            e.pingMs = -1;
            e.versionIssue = null;
        }
        CountDownLatch done = new CountDownLatch(list.size());
        for (Entry e : list) {
            prober.submit(() -> {
                try {
                    probe(seq, e);
                } finally {
                    done.countDown();
                }
            });
        }
        try {
            done.await(PING_TIMEOUT_MS * 2L + 1000L, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        for (Entry e : list) {
            if (seq == probeSeq && e.online == null) e.online = Boolean.FALSE;
        }
    }

    private void probe(int seq, Entry entry) {
        if (seq != probeSeq) return;
        long start = System.nanoTime();
        try (Socket socket = new Socket()) {
            ServerInfo info = entry.info;
            socket.connect(new InetSocketAddress(info.host, info.port), PING_TIMEOUT_MS);
            socket.setSoTimeout(PING_TIMEOUT_MS);
            BufferedReader in = new BufferedReader(
                    new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
            String hello = in.readLine();
            if (hello == null) throw new IOException("The server closed the connection.");
            int ms = (int) Math.max(1L, Math.round((System.nanoTime() - start) / 1_000_000.0));
            String issue = null;
            try {
                ServerVersion.checkHello(hello, clientVersion);
            } catch (ServerVersion.MismatchException e) {
                issue = e.playerMessage();
            }
            if (seq == probeSeq) {
                entry.pingMs = ms;
                entry.versionIssue = issue;
                entry.online = Boolean.TRUE;
            }
        } catch (Exception e) {
            if (seq == probeSeq) {
                entry.pingMs = -1;
                entry.versionIssue = null;
                entry.online = Boolean.FALSE;
            }
        }
    }

    // ---------------------------------------------------------------- cache

    private void loadCache() {
        try {
            if (!Files.isRegularFile(CACHE_FILE)) return;
            String text = Files.readString(CACHE_FILE, StandardCharsets.UTF_8);
            Object root = new JsonParser(text).parseValue();
            if (!(root instanceof Map<?, ?> obj)) return;
            long fetchedAt = asLong(obj.get("fetchedAt"), 0);
            List<Entry> parsed = parseServerArray(obj.get("servers"));
            if (fetchedAt > 0) {
                entries = Collections.unmodifiableList(parsed);
                lastAttemptAt = fetchedAt;
            }
        } catch (Exception ignored) {
            // A corrupt or old cache is ignored; the next refresh fetches fresh data.
        }
    }

    private void saveCache(long fetchedAt, List<Entry> list) {
        try {
            StringBuilder b = new StringBuilder();
            b.append("{\"fetchedAt\":").append(fetchedAt).append(",\"servers\":[");
            for (int i = 0; i < list.size(); i++) {
                if (i > 0) b.append(',');
                ServerInfo s = list.get(i).info;
                b.append("{\"id\":").append(s.id)
                        .append(",\"slug\":").append(quote(s.slug))
                        .append(",\"name\":").append(quote(s.name))
                        .append(",\"host\":").append(quote(s.host))
                        .append(",\"port\":").append(s.port)
                        .append(",\"players\":").append(s.players)
                        .append(",\"max_players\":").append(s.maxPlayers)
                        .append('}');
            }
            b.append("]}");
            Files.createDirectories(CACHE_FILE.getParent());
            Path tmp = CACHE_FILE.resolveSibling(CACHE_FILE.getFileName() + ".tmp");
            Files.writeString(tmp, b.toString(), StandardCharsets.UTF_8);
            try {
                Files.move(tmp, CACHE_FILE, StandardCopyOption.REPLACE_EXISTING,
                        StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException e) {
                Files.move(tmp, CACHE_FILE, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException ignored) {
            // The cache is only an optimization; keep going with in-memory data.
        }
    }

    // ---------------------------------------------------------------- JSON helpers

    private static List<Entry> parseServerArray(Object value) {
        List<Entry> result = new ArrayList<>();
        if (!(value instanceof List<?> array)) return result;
        for (Object item : array) {
            if (!(item instanceof Map<?, ?> obj)) continue;
            long id = asLong(obj.get("id"), 0);
            String slug = asString(obj.get("slug"), "");
            String name = asString(obj.get("name"), "").trim();
            String host = asString(obj.get("host"), "").trim();
            int port = (int) asLong(obj.get("port"), 25566);
            int players = (int) Math.max(0L, asLong(obj.get("players"), 0));
            int maxPlayers = (int) Math.max(0L, asLong(obj.get("max_players"), 0));
            if (name.isEmpty() || host.isEmpty()) continue;
            if (port < 1 || port > 65535) port = 25566;
            result.add(new Entry(new ServerInfo(id, slug, name, host, port, players, maxPlayers)));
        }
        return result;
    }

    private static long asLong(Object value, long fallback) {
        if (value instanceof Number n) return n.longValue();
        if (value instanceof String s) {
            try {
                return Long.parseLong(s.trim());
            } catch (NumberFormatException ignored) {
            }
        }
        return fallback;
    }

    private static String asString(Object value, String fallback) {
        return value instanceof String s ? s : fallback;
    }

    private static String quote(String s) {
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

    /** Small JSON parser for flat PostgREST rows and the local cache file. */
    private static final class JsonParser {
        private final String s;
        private int i;

        JsonParser(String s) {
            this.s = s;
        }

        Object parseValue() {
            skip();
            if (i >= s.length()) throw error();
            char c = s.charAt(i);
            return switch (c) {
                case '{' -> parseObject();
                case '[' -> parseArray();
                case '"' -> parseString();
                case 't' -> literal("true", Boolean.TRUE);
                case 'f' -> literal("false", Boolean.FALSE);
                case 'n' -> literal("null", null);
                default -> parseNumber();
            };
        }

        private Map<String, Object> parseObject() {
            Map<String, Object> map = new LinkedHashMap<>();
            i++;
            skip();
            if (peek('}')) {
                i++;
                return map;
            }
            while (true) {
                skip();
                if (i >= s.length() || s.charAt(i) != '"') throw error();
                String key = parseString();
                skip();
                if (i >= s.length() || s.charAt(i) != ':') throw error();
                i++;
                map.put(key, parseValue());
                skip();
                if (i >= s.length()) throw error();
                char c = s.charAt(i++);
                if (c == '}') return map;
                if (c != ',') throw error();
            }
        }

        private List<Object> parseArray() {
            List<Object> list = new ArrayList<>();
            i++;
            skip();
            if (peek(']')) {
                i++;
                return list;
            }
            while (true) {
                list.add(parseValue());
                skip();
                if (i >= s.length()) throw error();
                char c = s.charAt(i++);
                if (c == ']') return list;
                if (c != ',') throw error();
            }
        }

        private String parseString() {
            i++;
            StringBuilder b = new StringBuilder();
            while (i < s.length()) {
                char c = s.charAt(i++);
                if (c == '"') return b.toString();
                if (c != '\\') {
                    b.append(c);
                    continue;
                }
                if (i >= s.length()) throw error();
                char n = s.charAt(i++);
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
                        if (i + 4 > s.length()) throw error();
                        try {
                            b.append((char) Integer.parseInt(s.substring(i, i + 4), 16));
                        } catch (NumberFormatException e) {
                            throw error();
                        }
                        i += 4;
                    }
                    default -> throw error();
                }
            }
            throw error();
        }

        private Object parseNumber() {
            int start = i;
            if (peek('-')) i++;
            while (i < s.length() && Character.isDigit(s.charAt(i))) i++;
            boolean floating = false;
            if (peek('.')) {
                floating = true;
                i++;
                while (i < s.length() && Character.isDigit(s.charAt(i))) i++;
            }
            if (peek('e') || peek('E')) {
                floating = true;
                i++;
                if (peek('+') || peek('-')) i++;
                while (i < s.length() && Character.isDigit(s.charAt(i))) i++;
            }
            if (i == start) throw error();
            String text = s.substring(start, i);
            try {
                if (floating) return Double.parseDouble(text);
                return Long.parseLong(text);
            } catch (NumberFormatException e) {
                throw error();
            }
        }

        private Object literal(String word, Object value) {
            if (!s.startsWith(word, i)) throw error();
            i += word.length();
            return value;
        }

        private boolean peek(char c) {
            return i < s.length() && s.charAt(i) == c;
        }

        private void skip() {
            while (i < s.length()) {
                char c = s.charAt(i);
                if (c == ' ' || c == '\t' || c == '\n' || c == '\r') i++;
                else break;
            }
        }

        private IllegalArgumentException error() {
            return new IllegalArgumentException("Bad JSON at position " + i);
        }
    }
}
