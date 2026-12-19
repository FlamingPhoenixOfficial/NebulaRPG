package self.twilight.launcher;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;
import java.util.Base64;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Talks to Supabase Auth for sign up, sign in, session refresh and sign out.
 * Only the public publishable key is used here. No secret key ever ships in the launcher.
 * The refresh token is stored encrypted with Windows DPAPI (per-user) on Windows.
 */
public final class SupabaseAuth {
    public static final String SUPABASE_URL = "https://yuaswfcsoyuakkjstutk.supabase.co";
    public static final String PUBLISHABLE_KEY = "sb_publishable_RaV__CUpClzlcQXYEdSYFQ_Z6NLRHDk";

    public static final int MIN_PASSWORD_LENGTH = 12;

    private static final Path SESSION_FILE = Path.of(System.getProperty("user.home"), ".nebulapg", "session.dat");

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    // ------------------------------------------------------------------ Model

    public static final class Session {
        public final String accessToken;
        public final String refreshToken;
        public final long expiresAt; // epoch seconds
        public final String userId;
        public final String email;

        Session(String accessToken, String refreshToken, long expiresAt, String userId, String email) {
            this.accessToken = accessToken;
            this.refreshToken = refreshToken;
            this.expiresAt = expiresAt;
            this.userId = userId;
            this.email = email;
        }
    }

    /** Result of a sign up. When email confirmation is on, there is no session yet. */
    public static final class SignUpResult {
        public final boolean needsEmailConfirmation;
        public final Session session;

        SignUpResult(boolean needsEmailConfirmation, Session session) {
            this.needsEmailConfirmation = needsEmailConfirmation;
            this.session = session;
        }
    }

    /** User-facing error with a safe message. Never includes tokens or the password. */
    public static final class AuthException extends Exception {
        public AuthException(String message) {
            super(message);
        }
    }

    // ------------------------------------------------------------------ Calls

    public SignUpResult signUp(String email, String password) throws AuthException {
        String body = "{\"email\":" + quote(email) + ",\"password\":" + quote(password) + "}";
        HttpResponse<String> res = send(authRequest("/auth/v1/signup", PUBLISHABLE_KEY, body));
        checkError(res, true);
        String json = res.body();
        String access = jsonString(json, "access_token");
        if (access == null) {
            return new SignUpResult(true, null);
        }
        return new SignUpResult(false, parseSession(json, email));
    }

    public Session signIn(String email, String password) throws AuthException {
        String body = "{\"email\":" + quote(email) + ",\"password\":" + quote(password) + "}";
        HttpResponse<String> res = send(authRequest("/auth/v1/token?grant_type=password", PUBLISHABLE_KEY, body));
        checkError(res, true);
        return parseSession(res.body(), email);
    }

    /**
     * Supabase authorize URL for Discord sign in. Supabase adds the state value, stores the
     * PKCE challenge and then sends the browser on to Discord.
     */
    public static String discordAuthorizeUrl(String redirectTo, String codeChallenge) {
        return SUPABASE_URL + "/auth/v1/authorize?provider=discord"
                + "&redirect_to=" + urlEncode(redirectTo)
                + "&code_challenge=" + urlEncode(codeChallenge)
                + "&code_challenge_method=s256";
    }

    /**
     * Finishes Discord sign in with the one-time code from the browser callback and the PKCE
     * verifier that never left this computer. Returns a normal session.
     */
    public Session signInWithPkce(String authCode, String codeVerifier) throws AuthException {
        String body = "{\"auth_code\":" + quote(authCode) + ",\"code_verifier\":" + quote(codeVerifier) + "}";
        HttpResponse<String> res = send(authRequest("/auth/v1/token?grant_type=pkce", PUBLISHABLE_KEY, body));
        checkError(res, false);
        return parseSession(res.body(), null);
    }

    private static String urlEncode(String s) {
        return java.net.URLEncoder.encode(s, StandardCharsets.UTF_8);
    }

    public Session refresh(String refreshToken, String fallbackEmail) throws AuthException {
        String body = "{\"refresh_token\":" + quote(refreshToken) + "}";
        HttpResponse<String> res = send(authRequest("/auth/v1/token?grant_type=refresh_token", PUBLISHABLE_KEY, body));
        checkError(res, false);
        return parseSession(res.body(), fallbackEmail);
    }

    /**
     * Sends a password reset email through Supabase Auth. For unknown emails the service still
     * answers success, so the caller must show a neutral message and not reveal if an account exists.
     */
    public void resetPassword(String email) throws AuthException {
        String body = "{\"email\":" + quote(email) + "}";
        HttpResponse<String> res = send(authRequest("/auth/v1/recover", PUBLISHABLE_KEY, body));
        checkError(res, false);
    }

    /**
     * Sends a new sign up confirmation email through Supabase Auth.
     * Answers the same way for unknown emails (if the server allows it), so callers
     * should show a neutral message and not reveal if an account exists.
     */
    public void resendConfirmation(String email) throws AuthException {
        String body = "{\"type\":\"signup\",\"email\":" + quote(email) + "}";
        HttpResponse<String> res = send(authRequest("/auth/v1/resend", PUBLISHABLE_KEY, body));
        checkError(res, false);
    }

    /**
     * Permanently deletes the signed-in user's own account through the secure database function
     * public.delete_my_account(). The function takes no user ID: it always uses the account
     * proven by the access token, so a user can only delete themselves. If the access token has
     * expired, the session is refreshed once and the call is retried.
     */
    public void deleteAccount(Session session) throws AuthException {
        if (session == null || session.accessToken == null) {
            throw new AuthException("Please sign in again before deleting your account.");
        }
        HttpResponse<String> res = deleteRequest(session.accessToken);
        if (res.statusCode() == 401 && session.refreshToken != null) {
            Session fresh = refresh(session.refreshToken, session.email);
            res = deleteRequest(fresh.accessToken);
        }
        checkError(res, false);
    }

    private HttpResponse<String> deleteRequest(String accessToken) throws AuthException {
        HttpRequest req = HttpRequest.newBuilder(URI.create(SUPABASE_URL + "/rest/v1/rpc/delete_my_account"))
                .timeout(Duration.ofSeconds(20))
                .header("apikey", PUBLISHABLE_KEY)
                .header("Authorization", "Bearer " + accessToken)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .header("User-Agent", "NebulaRPGLauncher")
                .POST(HttpRequest.BodyPublishers.ofString("{}", StandardCharsets.UTF_8))
                .build();
        return send(req);
    }

    /** Reads the signed-in player's credits from their own profile row. */
    public long fetchCredits(Session session) throws AuthException {
        if (session == null || session.accessToken == null) return 0;
        HttpRequest req = HttpRequest.newBuilder(URI.create(SUPABASE_URL + "/rest/v1/profiles?id=eq."
                        + session.userId + "&select=credits"))
                .timeout(Duration.ofSeconds(15))
                .header("apikey", PUBLISHABLE_KEY)
                .header("Authorization", "Bearer " + session.accessToken)
                .header("Accept", "application/json")
                .header("User-Agent", "NebulaRPGLauncher")
                .GET()
                .build();
        HttpResponse<String> res = send(req);
        if (res.statusCode() != 200) return 0;
        Long credits = jsonLong(res.body(), "credits");
        return credits == null ? 0 : credits;
    }

    /** Reads the role from the account's own profile row for the given access token. */
    public String fetchRole(String accessToken, String userId) throws AuthException {
        if (accessToken == null || accessToken.isBlank() || userId == null || userId.isBlank()) return null;
        String uid = urlEncode(userId);
        HttpRequest req = HttpRequest.newBuilder(URI.create(SUPABASE_URL + "/rest/v1/profiles?id=eq."
                        + uid + "&select=role"))
                .timeout(Duration.ofSeconds(15))
                .header("apikey", PUBLISHABLE_KEY)
                .header("Authorization", "Bearer " + accessToken)
                .header("Accept", "application/json")
                .header("User-Agent", "NebulaRPG")
                .GET()
                .build();
        HttpResponse<String> res = send(req);
        if (res.statusCode() != 200) return null;
        return jsonString(res.body(), "role");
    }

    /** Best-effort revoke. Local sign out always happens even if the network call fails. */
    public void signOut(Session session) {
        if (session == null) return;
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(SUPABASE_URL + "/auth/v1/logout"))
                    .timeout(Duration.ofSeconds(10))
                    .header("apikey", PUBLISHABLE_KEY)
                    .header("Authorization", "Bearer " + session.accessToken)
                    .header("User-Agent", "NebulaRPGLauncher")
                    .POST(HttpRequest.BodyPublishers.noBody())
                    .build();
            http.send(req, HttpResponse.BodyHandlers.discarding());
        } catch (Exception ignored) {
        }
    }

    // --------------------------------------------------------------- Requests

    private HttpRequest authRequest(String path, String bearer, String jsonBody) {
        return HttpRequest.newBuilder(URI.create(SUPABASE_URL + path))
                .timeout(Duration.ofSeconds(20))
                .header("apikey", PUBLISHABLE_KEY)
                .header("Authorization", "Bearer " + bearer)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .header("User-Agent", "NebulaRPGLauncher")
                .POST(HttpRequest.BodyPublishers.ofString(jsonBody, StandardCharsets.UTF_8))
                .build();
    }

    private HttpResponse<String> send(HttpRequest req) throws AuthException {
        try {
            return http.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AuthException("Request was interrupted.");
        } catch (IOException e) {
            throw new AuthException("Could not reach the NebulaRPG account service. Check your internet connection.");
        }
    }

    private static void checkError(HttpResponse<String> res, boolean signUp) throws AuthException {
        int code = res.statusCode();
        if (code >= 200 && code < 300) return;
        String json = res.body() == null ? "" : res.body();
        String raw = firstNonNull(
                jsonString(json, "error_description"),
                jsonString(json, "msg"),
                jsonString(json, "message"),
                jsonString(json, "error"));
        String lower = raw == null ? "" : raw.toLowerCase(Locale.ROOT);

        if (lower.contains("invalid login credentials")) {
            throw new AuthException("Wrong email or password.");
        }
        if (lower.contains("email not confirmed")) {
            throw new AuthException("Please confirm your email first. Check your inbox for the link.");
        }
        if (lower.contains("already registered") || lower.contains("already exists")) {
            throw new AuthException("An account with this email already exists. Try signing in.");
        }
        if (lower.contains("password should be") || lower.contains("password is too weak")) {
            throw new AuthException("Password is too weak. Use at least " + MIN_PASSWORD_LENGTH + " characters.");
        }
        if (lower.contains("unable to validate email") || lower.contains("invalid email")) {
            throw new AuthException("That email address is not valid.");
        }
        if (lower.contains("for security purposes") || lower.contains("only request this after")) {
            throw new AuthException("Please wait a moment before trying again.");
        }
        if (lower.contains("already confirmed") || lower.contains("already verified")) {
            throw new AuthException("This email is already confirmed. You can sign in.");
        }
        if (lower.contains("email rate limit") || lower.contains("over_email_send_rate_limit")) {
            throw new AuthException("Too many emails sent. Wait a bit and try again.");
        }
        if (code == 429 || lower.contains("rate limit")) {
            throw new AuthException("Too many attempts. Wait a minute and try again.");
        }
        if (lower.contains("flow_state_not_found") || lower.contains("flow state")
                || lower.contains("pkce") || lower.contains("code verifier") || lower.contains("code challenge")) {
            throw new AuthException("Discord sign in expired. Please try again.");
        }
        if (lower.contains("signups not allowed") || lower.contains("signup is disabled")) {
            throw new AuthException("Sign up is currently disabled.");
        }
        if (signUp && (lower.contains("database error") || lower.contains("unexpected_failure"))) {
            throw new AuthException("Could not create the account. Please try again.");
        }
        throw new AuthException("Account service error (" + code + "). Please try again.");
    }

    private static Session parseSession(String json, String fallbackEmail) throws AuthException {
        String access = jsonString(json, "access_token");
        String refresh = jsonString(json, "refresh_token");
        Long expiresIn = jsonLong(json, "expires_in");
        if (access == null || refresh == null || expiresIn == null) {
            throw new AuthException("Unexpected response from the account service.");
        }
        String userJson = jsonObject(json, "user");
        String userId = userJson == null ? null : jsonString(userJson, "id");
        String email = userJson == null ? null : jsonString(userJson, "email");
        if (userId == null || email == null) {
            throw new AuthException("Unexpected response from the account service.");
        }
        long expiresAt = System.currentTimeMillis() / 1000L + expiresIn;
        return new Session(access, refresh, expiresAt, userId, email);
    }

    // ---------------------------------------------------------- Session storage

    /**
     * Returns the saved refresh token, or null. The file holds only the encrypted refresh token:
     * no access token, no email, no user ID. The rest of the session is fetched fresh on startup.
     */
    public String loadStoredRefreshToken() {
        try {
            if (!Files.isRegularFile(SESSION_FILE)) return null;
            byte[] raw = Files.readAllBytes(SESSION_FILE);
            byte[] plain = unprotect(raw);
            if (plain == null) return null;
            String token = new String(plain, StandardCharsets.UTF_8).trim();
            if (token.isEmpty() || !token.matches("[A-Za-z0-9._~+/=-]+")) return null;
            return token;
        } catch (Exception e) {
            return null;
        }
    }

    /** Saves only the refresh token, encrypted. The access token is never written to disk. */
    public void storeRefreshToken(String refreshToken) {
        try {
            Files.createDirectories(SESSION_FILE.getParent());
            byte[] data = protect(refreshToken.getBytes(StandardCharsets.UTF_8));
            Files.write(SESSION_FILE, data);
            restrictPermissions(SESSION_FILE);
        } catch (Exception ignored) {
        }
    }

    public void clearStoredSession() {
        try {
            Files.deleteIfExists(SESSION_FILE);
        } catch (Exception ignored) {
        }
    }

    private static void restrictPermissions(Path file) {
        try {
            if (!System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win")) {
                Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-------"));
            }
        } catch (Exception ignored) {
        }
    }

    private static boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
    }

    /** Encrypts data with Windows DPAPI (current user). Falls back to raw bytes on other systems. */
    private static byte[] protect(byte[] data) {
        if (!isWindows()) return data;
        byte[] out = dpapi("Protect", data);
        return out != null ? out : data;
    }

    private static byte[] unprotect(byte[] data) {
        if (!isWindows()) return data;
        return dpapi("Unprotect", data);
    }

    /**
     * Runs DPAPI Protect/Unprotect through PowerShell. The script is fixed and reads/writes
     * base64 over stdin/stdout, so no user data is ever placed into the command line.
     */
    private static byte[] dpapi(String method, byte[] data) {
        try {
            String script = "Add-Type -AssemblyName System.Security;"
                    + "$in=[Console]::In.ReadToEnd().Trim();"
                    + "$b=[Convert]::FromBase64String($in);"
                    + "$o=[System.Security.Cryptography.ProtectedData]::" + method + "($b,$null,[System.Security.Cryptography.DataProtectionScope]::CurrentUser);"
                    + "[Console]::Out.Write([Convert]::ToBase64String($o))";
            String encoded = Base64.getEncoder().encodeToString(script.getBytes(StandardCharsets.UTF_16LE));
            Process p = new ProcessBuilder("powershell.exe", "-NoProfile", "-NonInteractive", "-EncodedCommand", encoded)
                    .redirectErrorStream(false)
                    .start();
            try (var out = p.getOutputStream()) {
                out.write(Base64.getEncoder().encodeToString(data).getBytes(StandardCharsets.US_ASCII));
            }
            byte[] result = p.getInputStream().readAllBytes();
            p.getErrorStream().readAllBytes();
            if (!p.waitFor(15, java.util.concurrent.TimeUnit.SECONDS)) {
                p.destroyForcibly();
                return null;
            }
            if (p.exitValue() != 0) return null;
            String text = new String(result, StandardCharsets.US_ASCII).trim();
            if (text.isEmpty()) return null;
            return Base64.getDecoder().decode(text);
        } catch (Exception e) {
            return null;
        }
    }

    // ------------------------------------------------------------ Tiny JSON I/O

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

    private static String firstNonNull(String... values) {
        for (String v : values) if (v != null) return v;
        return null;
    }

    /**
     * Reads a string value for key from flat JSON. Good enough for our known shapes.
     * Scans by hand instead of a regex: a regex over a long value such as an access token
     * can overflow the stack of a background thread.
     */
    private static String jsonString(String json, String key) {
        if (json == null) return null;
        String needle = "\"" + key + "\"";
        int from = 0;
        while (true) {
            int i = json.indexOf(needle, from);
            if (i < 0) return null;
            from = i + needle.length();
            int p = skipWhitespace(json, from);
            if (p >= json.length() || json.charAt(p) != ':') continue; // key used as a value
            p = skipWhitespace(json, p + 1);
            if (p >= json.length() || json.charAt(p) != '"') continue; // value is not a string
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
                            j += 4;
                        } catch (NumberFormatException e) {
                            return null;
                        }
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

    private static Long jsonLong(String json, String key) {
        if (json == null) return null;
        Matcher m = Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:\\s*(-?\\d+)").matcher(json);
        if (!m.find()) return null;
        try {
            return Long.parseLong(m.group(1));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** Extracts a nested JSON object for key (handles strings and one level of nesting). */
    private static String jsonObject(String json, String key) {
        if (json == null) return null;
        Matcher m = Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:\\s*\\{").matcher(json);
        if (!m.find()) return null;
        int start = m.end() - 1;
        int depth = 0;
        boolean inString = false;
        boolean escape = false;
        for (int i = start; i < json.length(); i++) {
            char c = json.charAt(i);
            if (inString) {
                if (escape) escape = false;
                else if (c == '\\') escape = true;
                else if (c == '"') inString = false;
            } else {
                if (c == '"') inString = true;
                else if (c == '{') depth++;
                else if (c == '}') {
                    depth--;
                    if (depth == 0) return json.substring(start, i + 1);
                }
            }
        }
        return null;
    }
}
