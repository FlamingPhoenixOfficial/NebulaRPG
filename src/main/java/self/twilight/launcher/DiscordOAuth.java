package self.twilight.launcher;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.awt.Desktop;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Discord sign in through Supabase Auth with PKCE.
 *
 * The launcher opens a short-lived listener on 127.0.0.1, sends the browser to Supabase's
 * authorize endpoint for Discord, and waits for the one-time code that Supabase sends back
 * to the listener. The PKCE verifier never leaves this computer until the launcher exchanges
 * the code for a session. No secret key is used here.
 */
final class DiscordOAuth {
    static final int PORT = 53682;
    static final String REDIRECT_URI = "http://127.0.0.1:" + PORT + "/callback";
    private static final long TIMEOUT_SECONDS = 300;

    private DiscordOAuth() {
    }

    /** User-facing error while starting or finishing the browser sign in. */
    static final class FlowException extends Exception {
        FlowException(String message) {
            super(message);
        }
    }

    /** The sign in was stopped because the account dialog was closed. */
    static final class CancelledException extends Exception {
        CancelledException() {
            super("Cancelled");
        }
    }

    /** Random PKCE verifier (64 URL-safe characters). */
    static String newVerifier() {
        byte[] bytes = new byte[48];
        new SecureRandom().nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /** S256 code challenge for the verifier. */
    static String challenge(String verifier) throws FlowException {
        try {
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            return Base64.getUrlEncoder().withoutPadding()
                    .encodeToString(sha.digest(verifier.getBytes(StandardCharsets.US_ASCII)));
        } catch (Exception e) {
            throw new FlowException("Could not start Discord sign in. Please try again.");
        }
    }

    /** One pending sign in: a loopback listener that waits for the browser callback. */
    static final class Pending {
        private final HttpServer server;
        private final CompletableFuture<String> code = new CompletableFuture<>();
        private final AtomicBoolean stopped = new AtomicBoolean(false);

        private Pending(HttpServer server) {
            this.server = server;
        }

        void cancel() {
            stopServer(0);
            code.completeExceptionally(new CancelledException());
        }

        /** Stops the listener but lets any reply that is already being sent finish. */
        void close() {
            stopServer(1);
        }

        private void stopServer(int delaySeconds) {
            if (!stopped.compareAndSet(false, true)) return;
            try {
                server.stop(delaySeconds);
            } catch (Exception ignored) {
            }
        }
    }

    /** Starts the loopback listener on this computer only. */
    static Pending start() throws FlowException {
        HttpServer server;
        try {
            server = HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), PORT), 0);
        } catch (IOException e) {
            throw new FlowException("Could not start Discord sign in. Close other sign in windows and try again.");
        }
        Pending pending = new Pending(server);
        server.createContext("/callback", exchange -> handleCallback(exchange, pending));
        server.start();
        return pending;
    }

    /** Waits for the one-time code from the browser callback. */
    static String waitForCode(Pending pending) throws FlowException, CancelledException {
        try {
            return pending.code.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (TimeoutException e) {
            throw new FlowException("Discord sign in timed out. Please try again.");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new CancelledException();
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof CancelledException ce) throw ce;
            if (cause instanceof FlowException fe) throw fe;
            throw new FlowException("Discord sign in failed. Please try again.");
        }
    }

    /** Opens the system browser at the Discord sign in URL. */
    static void openBrowser(String url) throws FlowException {
        try {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(URI.create(url));
                return;
            }
        } catch (Exception ignored) {
        }
        try {
            String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
            if (os.contains("win")) {
                new ProcessBuilder("rundll32", "url.dll,FileProtocolHandler", url).start();
            } else if (os.contains("mac")) {
                new ProcessBuilder("open", url).start();
            } else {
                new ProcessBuilder("xdg-open", url).start();
            }
        } catch (Exception e) {
            throw new FlowException("Could not open your browser. Open this link by hand to sign in with Discord: " + url);
        }
    }

    // ------------------------------------------------------------- Callback

    private static void handleCallback(HttpExchange exchange, Pending pending) throws IOException {
        try {
            if (!"GET".equalsIgnoreCase(exchange.getRequestMethod())) {
                respond(exchange, 405, page("Not allowed", "Open NebulaRPG and press Sign in with Discord again."));
                return;
            }
            if (pending.code.isDone()) {
                respond(exchange, 200, page("Already handled",
                        "This sign in response was already used. You can close this window."));
                return;
            }
            Map<String, String> params = parseQuery(exchange.getRequestURI().getRawQuery());
            String code = params.get("code");
            if (code != null && !code.isEmpty()) {
                // Send the reply page first, then wake the launcher. Otherwise the launcher
                // can stop the listener before the browser has received the page.
                respond(exchange, 200, page("Sign in complete",
                        "You can close this window and return to NebulaRPG."));
                pending.code.complete(code);
                return;
            }
            String error = params.get("error");
            String errorCode = params.get("error_code");
            String key = (error != null ? error : errorCode == null ? "" : errorCode).toLowerCase(Locale.ROOT);
            boolean cancelled = key.contains("access_denied") || key.contains("cancel");
            respond(exchange, 200, page("Sign in failed", cancelled
                    ? "Discord sign in was cancelled. You can close this window and return to NebulaRPG."
                    : "Discord sign in failed. You can close this window and try again in NebulaRPG."));
            pending.code.completeExceptionally(new FlowException(
                    cancelled ? "Discord sign in was cancelled." : "Discord sign in failed. Please try again."));
        } catch (Exception e) {
            try {
                respond(exchange, 500, page("Sign in failed",
                        "You can close this window and try again in NebulaRPG."));
            } catch (Exception ignored) {
            }
        } finally {
            exchange.close();
        }
    }

    private static Map<String, String> parseQuery(String raw) {
        Map<String, String> out = new HashMap<>();
        if (raw == null || raw.isEmpty()) return out;
        for (String pair : raw.split("&")) {
            if (pair.isEmpty()) continue;
            int eq = pair.indexOf('=');
            String key = eq < 0 ? pair : pair.substring(0, eq);
            String value = eq < 0 ? "" : pair.substring(eq + 1);
            out.put(URLDecoder.decode(key, StandardCharsets.UTF_8), URLDecoder.decode(value, StandardCharsets.UTF_8));
        }
        return out;
    }

    private static void respond(HttpExchange exchange, int status, String html) throws IOException {
        byte[] body = html.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "text/html; charset=utf-8");
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        exchange.getResponseHeaders().set("Content-Security-Policy", "default-src 'none'; style-src 'unsafe-inline'");
        exchange.sendResponseHeaders(status, body.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(body);
        }
    }

    private static String page(String title, String text) {
        return "<!doctype html><html><head><meta charset=\"utf-8\"><title>" + escape(title) + "</title></head>"
                + "<body style=\"font-family:Segoe UI,Arial,sans-serif;background:#14171d;color:#e8eaee;"
                + "display:flex;align-items:center;justify-content:center;height:100vh;margin:0\">"
                + "<div style=\"text-align:center;max-width:460px;padding:24px\">"
                + "<h1 style=\"font-size:22px\">" + escape(title) + "</h1>"
                + "<p style=\"color:#8b919c;font-size:15px\">" + escape(text) + "</p></div></body></html>";
    }

    private static String escape(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }
}
