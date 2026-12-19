package self.twilight.game;

import self.twilight.launcher.SupabaseAuth;

import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Resolves the signed-in account from the launcher token or the saved launcher session.
 * Keeps the usable access token for server login and the role for admin-only options.
 */
public final class DevAccess {
    private final CountDownLatch resolvedLatch = new CountDownLatch(1);
    private volatile boolean resolved;
    private volatile boolean admin;
    private volatile String accessToken;
    private volatile String userId;

    public DevAccess() {
        Thread t = new Thread(this::check, "NebulaDevAccess");
        t.setDaemon(true);
        t.start();
    }

    public boolean isAdmin() {
        return admin;
    }

    public boolean isResolved() {
        return resolved;
    }

    public String accessToken() {
        return accessToken;
    }

    public String userId() {
        return userId;
    }

    /** Waits until the account check finishes, then returns the usable token or null. */
    public String awaitAccessToken(long timeoutMs) {
        try {
            if (!resolvedLatch.await(timeoutMs, TimeUnit.MILLISECONDS)) return null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        }
        return accessToken;
    }

    public static boolean isAdminRole(String role) {
        if (role == null) return false;
        String r = role.trim().toLowerCase(Locale.ROOT);
        return r.equals("admin") || r.equals("gamemaster");
    }

    private void check() {
        try {
            SupabaseAuth auth = new SupabaseAuth();
            String token = System.getenv("NEBULAPG_ACCESS_TOKEN");
            String uid = System.getenv("NEBULAPG_USER_ID");
            String role = null;
            if (token != null && !token.isBlank() && uid != null && !uid.isBlank()) {
                accessToken = token;
                userId = uid;
                try {
                    role = auth.fetchRole(token, uid);
                } catch (Exception ignored) {
                    // Expired or rejected launcher token: try the saved session below.
                }
            }
            if (role == null) {
                // No usable launcher token: refresh the saved launcher session instead.
                String refresh = auth.loadStoredRefreshToken();
                if (refresh != null) {
                    SupabaseAuth.Session session = auth.refresh(refresh, null);
                    if (session.refreshToken != null && !session.refreshToken.isBlank()) {
                        auth.storeRefreshToken(session.refreshToken);
                    }
                    accessToken = session.accessToken;
                    userId = session.userId;
                    role = auth.fetchRole(session.accessToken, session.userId);
                }
            }
            admin = isAdminRole(role);
        } catch (Exception ignored) {
            admin = false;
        } finally {
            resolved = true;
            resolvedLatch.countDown();
        }
    }
}
