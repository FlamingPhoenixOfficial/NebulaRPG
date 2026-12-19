package self.twilight.game;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Version check between the game client and a NebulaRPG server.
 *
 * Both sides must run the same version. The server sends its version in the hello message
 * and also refuses a login from another version. This client-side check runs first, so the
 * player gets a clear message before any login is tried.
 */
public final class ServerVersion {
    /** Thrown when the client and the server do not run the same version. */
    public static final class MismatchException extends Exception {
        public final String clientVersion;
        public final String serverVersion; // null when the server did not send a version

        MismatchException(String clientVersion, String serverVersion) {
            super(message(clientVersion, serverVersion));
            this.clientVersion = clientVersion;
            this.serverVersion = serverVersion;
        }

        /** Plain message to show the player. */
        public String playerMessage() {
            return message(clientVersion, serverVersion);
        }

        private static String message(String clientVersion, String serverVersion) {
            if (serverVersion == null) {
                return "This server did not say which NebulaRPG version it runs. "
                        + "Please update your launcher and try again.";
            }
            return "Your NebulaRPG version (" + clientVersion + ") does not match the server version ("
                    + serverVersion + "). Please update your launcher and try again.";
        }
    }

    private static final Pattern HELLO = Pattern.compile("\"type\"\\s*:\\s*\"hello\"");
    private static final Pattern VERSION = Pattern.compile("\"version\"\\s*:\\s*\"([^\"]{1,32})\"");

    private ServerVersion() {
    }

    /**
     * Connects to the server, reads its hello message, checks the version and closes the socket.
     * Returns the server version when it matches clientVersion.
     */
    public static String checkServer(String host, int port, String clientVersion, int timeoutMs)
            throws IOException, MismatchException {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, port), timeoutMs);
            socket.setSoTimeout(timeoutMs);
            BufferedReader in = new BufferedReader(
                    new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
            String hello = in.readLine();
            if (hello == null) throw new IOException("The server closed the connection.");
            return checkHello(hello, clientVersion);
        }
    }

    /** Checks the version inside the server hello line against the client version. */
    public static String checkHello(String helloLine, String clientVersion) throws MismatchException {
        String serverVersion = null;
        if (helloLine != null && HELLO.matcher(helloLine).find()) {
            Matcher m = VERSION.matcher(helloLine);
            if (m.find()) serverVersion = m.group(1);
        }
        if (serverVersion == null || !serverVersion.equals(clientVersion)) {
            throw new MismatchException(clientVersion, serverVersion);
        }
        return serverVersion;
    }
}
