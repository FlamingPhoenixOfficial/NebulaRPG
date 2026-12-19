package self.twilight.game;

import org.joml.Vector3f;

import java.util.ArrayDeque;
import java.util.List;
import java.util.Locale;

import static org.lwjgl.glfw.GLFW.GLFW_KEY_BACKSPACE;
import static org.lwjgl.glfw.GLFW.GLFW_KEY_ENTER;
import static org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE;
import static org.lwjgl.glfw.GLFW.GLFW_KEY_KP_ENTER;

/**
 * In-game menu system: main menu, pause menu, options, sound, settings, controls,
 * server list and the F3 debug overlay. Drawn in logical pixels, where a
 * 720-pixel-high framebuffer is always 720 logical pixels tall.
 */
public class GameUi {
    public enum Screen { PLAYING, MAIN_MENU, PAUSE, ADMIN_PANEL, OPTIONS, SOUNDS, SETTINGS, CONTROLS, SERVERS }

    public interface Host {
        void startGame();

        void quitGame();

        void videoChanged();

        void uiClick();
    }

    private static final int SL_MASTER = 1;
    private static final int SL_MUSIC = 2;
    private static final int SL_BLOCKS = 3;
    private static final int SL_EFFECTS = 4;
    private static final int SL_AMBIENT = 5;
    private static final int SL_UI = 6;
    private static final int SL_FOV = 10;
    private static final int SL_DISTANCE = 11;
    private static final int SL_BRIGHTNESS = 12;

    private static final int F_SMALL = UiRenderer.FONT_SMALL;
    private static final int F_BODY = UiRenderer.FONT_BODY;
    private static final int F_HEADING = UiRenderer.FONT_HEADING;
    private static final int F_TITLE = UiRenderer.FONT_TITLE;

    private static final int BTN_SECONDARY = 0;
    private static final int BTN_PRIMARY = 1;

    // Design system colours: dark teal glass, antique gold lines, emerald accents.
    private static final float[] C_PANEL = rgb(0x0c1b1f, 0.95f);
    private static final float[] C_PANEL_INNER = rgb(0x142a2e, 1f);
    private static final float[] C_GOLD = rgb(0xc9a86a, 1f);
    private static final float[] C_GOLD_LIGHT = rgb(0xe4c88c, 1f);
    private static final float[] C_GOLD_DIM = rgb(0x8b7a56, 0.9f);
    private static final float[] C_GOLD_LINE = rgb(0xc9a86a, 0.75f);
    private static final float[] C_TEXT = rgb(0xeef3f0, 1f);
    private static final float[] C_CREAM = rgb(0xefe6cf, 1f);
    private static final float[] C_SUBTITLE = rgb(0xd8ccb4, 1f);
    private static final float[] C_MUTED = rgb(0x95a8a5, 1f);
    private static final float[] C_HINT = rgb(0xd7e1dd, 0.92f);
    private static final float[] C_ACCENT = rgb(0x6fe3c0, 1f);
    private static final float[] C_ONLINE = rgb(0x4fe0a8, 1f);
    private static final float[] C_BTN = rgb(0x1b2a30, 1f);
    private static final float[] C_BTN_HOVER = rgb(0x263a42, 1f);
    private static final float[] C_BTN_BORDER = rgb(0x4a6068, 1f);
    private static final float[] C_GREEN = rgb(0x1d9b74, 1f);
    private static final float[] C_GREEN_HOVER = rgb(0x26b78b, 1f);
    private static final float[] C_GREEN_LIGHT = rgb(0x8ef0cf, 1f);
    private static final float[] C_GREEN_DARK = rgb(0x0f6b5b, 1f);
    private static final float[] C_EMERALD = rgb(0x1fc79a, 1f);
    private static final float[] C_WHITE_TEXT = rgb(0xf6fbf8, 1f);
    private static final float[] C_DISABLED_BG = rgb(0x132024, 1f);
    private static final float[] C_DISABLED_BORDER = rgb(0x273b40, 1f);
    private static final float[] C_DISABLED_TEXT = rgb(0x5f7274, 1f);
    private static final float[] C_TRACK = rgb(0x22383d, 1f);
    private static final float[] C_TEAL = rgb(0x2fc59c, 1f);
    private static final float[] C_TEAL_LIGHT = rgb(0x5fe0b8, 1f);
    private static final float[] C_KNOB = rgb(0xf4f7f5, 1f);
    private static final float[] C_CARD = rgb(0x0e2024, 1f);
    private static final float[] C_CARD_BORDER = rgb(0x34505a, 1f);
    private static final float[] C_CARD_SELECTED = rgb(0x103a36, 0.98f);
    private static final float[] C_CARD_SELECTED_BORDER = rgb(0x3fd0a8, 1f);
    private static final float[] C_BADGE = rgb(0x16282d, 1f);
    private static final float[] C_OFFLINE = rgb(0xd07a6e, 1f);
    private static final float[] C_MENU_BTN_TOP = rgb(0x24444c, 0.97f);
    private static final float[] C_MENU_BTN_BOTTOM = rgb(0x0c1d23, 0.98f);
    private static final float[] C_MENU_BTN_BORDER = rgb(0x6f8078, 0.95f);
    private static final float[] C_MENU_PLAY_TOP = rgb(0x35c59a, 1f);
    private static final float[] C_MENU_PLAY_BOTTOM = rgb(0x137461, 1f);
    private static final float[] C_MENU_PLAY_TOP_HOVER = rgb(0x48ddb2, 1f);
    private static final float[] C_MENU_PLAY_BOTTOM_HOVER = rgb(0x178b75, 1f);
    private static final float[] C_MENU_GOLD_MAIN = rgb(0xe8c27f, 1f);
    private static final float[] C_MENU_GOLD_LIGHT = rgb(0xfff0c4, 1f);
    private static final int ICON_PLAY = 0;
    private static final int ICON_OPTIONS = 1;
    private static final int ICON_QUIT = 2;
    private static final int SERVERS_PER_PAGE = 3;
    private static final int ADMIN_MAX_LOG = 8;
    private static final int ADMIN_MAX_INPUT = 200;

    private final GameSettings settings;
    private final String version;
    private final Host host;
    private final UiRenderer r;
    private final ServerList serverList;
    private final DevAccess devAccess;
    private final MultiplayerClient multiplayer;

    private Screen screen = Screen.MAIN_MENU;
    private Screen optionsRoot = Screen.MAIN_MENU;
    private Screen serversRoot = Screen.MAIN_MENU;
    private boolean rebinding;
    private int rebindAction = -1;
    private int activeSlider = -1;
    private int selectedRealm = 0;
    private String serverMessage = null;
    private volatile boolean joinFinished = false;
    private volatile boolean joinSuccess = false;
    private volatile String joinError = null;
    private volatile int joinGeneration = 0;
    private volatile boolean joinInProgress = false;
    private final ArrayDeque<String> adminLog = new ArrayDeque<>();
    private String adminInput = "";
    private String adminTargetId = null;
    private String adminTargetLabel = null;
    private boolean adminNeedsRefresh = false;

    private double time;
    private float lw = 1280f;
    private float lh = 720f;
    private float mouseX;
    private float mouseY;
    private boolean mouseDown;
    private boolean mousePressed;
    private boolean mouseReleased;
    private boolean suppressClick;

    public GameUi(GameSettings settings, String version, Host host, UiRenderer renderer) {
        this.settings = settings;
        this.version = version;
        this.host = host;
        this.r = renderer;
        this.serverList = new ServerList(version);
        this.devAccess = new DevAccess();
        this.multiplayer = new MultiplayerClient(version);
    }

    private static float[] rgb(int hex, float a) {
        return new float[]{
                ((hex >> 16) & 0xFF) / 255f,
                ((hex >> 8) & 0xFF) / 255f,
                (hex & 0xFF) / 255f,
                a
        };
    }

    public Screen screen() {
        return screen;
    }

    /** Sets the animation time in seconds for the menu scene. */
    public void setTime(double t) {
        this.time = t;
    }

    public void setScreen(Screen s) {
        if (s == screen) return;
        screen = s;
        if (s != Screen.CONTROLS) cancelRebind();
        if (s != Screen.SOUNDS && s != Screen.SETTINGS) activeSlider = -1;
        if (s == Screen.SERVERS) {
            serverMessage = null;
            serverList.ensureFresh();
        }
        if (s == Screen.ADMIN_PANEL) {
            adminInput = "";
            adminLog.clear();
            adminTargetId = null;
            adminTargetLabel = null;
            adminNeedsRefresh = true;
        }
    }

    /** True when the title panorama should be shown behind the current screen. */
    public boolean isPanorama() {
        if (screen == Screen.MAIN_MENU) return true;
        if (screen == Screen.SERVERS) {
            return serversRoot == Screen.MAIN_MENU || optionsRoot == Screen.MAIN_MENU;
        }
        return optionsRoot == Screen.MAIN_MENU && (screen == Screen.OPTIONS || screen == Screen.SOUNDS
                || screen == Screen.SETTINGS || screen == Screen.CONTROLS);
    }

    // ---------------------------------------------------------------- input

    /** Called for each GLFW key press before other handling. Returns true when consumed. */
    public boolean handleKey(int key) {
        if (screen == Screen.CONTROLS && rebinding) {
            if (key == GLFW_KEY_ESCAPE) {
                cancelRebind();
            } else {
                finishRebind(key);
            }
            return true;
        }
        if (screen == Screen.ADMIN_PANEL) {
            if (key == GLFW_KEY_BACKSPACE) {
                if (!adminInput.isEmpty()) adminInput = adminInput.substring(0, adminInput.length() - 1);
                return true;
            }
            if (key == GLFW_KEY_ENTER || key == GLFW_KEY_KP_ENTER) {
                submitAdminCommand();
                return true;
            }
        }
        if (key == GLFW_KEY_ESCAPE) {
            switch (screen) {
                case PLAYING -> setScreen(Screen.PAUSE);
                case PAUSE -> setScreen(Screen.PLAYING);
                case ADMIN_PANEL, OPTIONS, SOUNDS, SETTINGS, CONTROLS, SERVERS -> goBack();
                case MAIN_MENU -> {
                    // No action on the title screen.
                }
            }
            return true;
        }
        return false;
    }

    /** Adds typed characters to the admin command input. */
    public void handleChar(int codepoint) {
        if (screen != Screen.ADMIN_PANEL) return;
        if (codepoint < 32 || codepoint > 126) return;
        if (adminInput.length() >= ADMIN_MAX_INPUT) return;
        adminInput += (char) codepoint;
    }

    /** Called when a mouse button is pressed while menus are open. Used for key rebinding. */
    public boolean handleMouseButton(int button) {
        if (screen == Screen.CONTROLS && rebinding) {
            finishRebind(GameSettings.mouseCode(button));
            suppressClick = true;
            return true;
        }
        return false;
    }

    private void startRebind(int action) {
        rebinding = true;
        rebindAction = action;
        host.uiClick();
    }

    private void cancelRebind() {
        rebinding = false;
        rebindAction = -1;
    }

    private void finishRebind(int code) {
        if (rebindAction >= 0) {
            settings.setKey(rebindAction, code);
            settings.save();
        }
        rebinding = false;
        rebindAction = -1;
        host.uiClick();
    }

    private void goBack() {
        switch (screen) {
            case OPTIONS -> setScreen(optionsRoot);
            case ADMIN_PANEL -> setScreen(Screen.PAUSE);
            case SERVERS -> backFromServers();
            case SOUNDS, SETTINGS, CONTROLS -> setScreen(Screen.OPTIONS);
            default -> {
            }
        }
    }

    private void backFromServers() {
        if (joinInProgress) cancelJoin();
        if (serversRoot == Screen.OPTIONS) setScreen(Screen.OPTIONS);
        else setScreen(Screen.MAIN_MENU);
    }

    /** Closes the network connection when the window closes. */
    public void shutdown() {
        cancelJoin();
        multiplayer.shutdown();
    }

    /** Handles connection loss and collects admin command replies from the server. */
    public void pollConnection() {
        if (!multiplayer.isConnected()) {
            if (screen == Screen.PLAYING || screen == Screen.PAUSE || screen == Screen.ADMIN_PANEL) {
                String reason = multiplayer.errorMessage();
                multiplayer.disconnect();
                serversRoot = Screen.MAIN_MENU;
                setScreen(Screen.SERVERS);
                serverMessage = reason == null || reason.isBlank()
                        ? "Disconnected from the server." : "Disconnected: " + reason;
            }
            return;
        }
        String msg;
        while ((msg = multiplayer.pollAdminMessage()) != null) pushAdminLog(msg);
    }

    private void pushAdminLog(String s) {
        adminLog.addLast(s);
        while (adminLog.size() > ADMIN_MAX_LOG) adminLog.removeFirst();
    }

    // ---------------------------------------------------------------- draw

    /**
     * @param leftPresses   number of left-button press events since the last frame
     * @param leftReleases  number of left-button release events since the last frame
     */
    public void draw(float width, float height, float mx, float my, boolean leftDown, int leftPresses,
                     int leftReleases, PerformanceMonitor stats) {
        lw = width;
        lh = height;
        mouseX = mx;
        mouseY = my;
        mousePressed = leftPresses > 0;
        mouseReleased = leftReleases > 0;
        mouseDown = leftDown;
        if (suppressClick) {
            mousePressed = false;
            suppressClick = false;
        }
        if (mouseReleased && activeSlider != -1) {
            activeSlider = -1;
            settings.save();
        }
        if (joinFinished) {
            joinFinished = false;
            joinInProgress = false;
            if (joinSuccess) {
                serverMessage = null;
                host.startGame();
                setScreen(Screen.PLAYING);
            } else {
                serverMessage = joinError == null || joinError.isBlank()
                        ? "Could not connect to the server." : joinError;
            }
        }
        switch (screen) {
            case MAIN_MENU -> drawMainMenu(stats);
            case PAUSE -> drawPause();
            case ADMIN_PANEL -> drawAdminPanel();
            case OPTIONS -> drawOptions();
            case SOUNDS -> drawSounds();
            case SETTINGS -> drawSettings();
            case CONTROLS -> drawControls();
            case SERVERS -> drawServers();
            case PLAYING -> {
            }
        }
        if (screen != Screen.PLAYING && screen != Screen.MAIN_MENU) {
            screenFrame();
        }
    }

    /** Recessed glass box used inside panels for lists, inputs and logs. */
    private void insetBox(float x, float y, float w, float h) {
        fill(x, y, w, h, 9f, 0.26f, 0.38f, 0.40f, 0.75f);
        r.roundedRectGradient(x + 1.2f, y + 1.2f, w - 2.4f, h - 2.4f, 7.8f,
                0.07f, 0.15f, 0.17f, 0.92f, 0.025f, 0.06f, 0.08f, 0.94f);
        r.roundedRect(x + 5f, y + 3f, w - 10f, Math.min(18f, h * 0.25f), 3f, 1f, 1f, 1f, 0.035f);
    }

    private boolean inside(float x, float y, float w, float h) {
        return mouseX >= x && mouseX <= x + w && mouseY >= y && mouseY <= y + h;
    }

    private void fill(float x, float y, float w, float h, float rad, float[] c) {
        r.roundedRect(x, y, w, h, rad, c[0], c[1], c[2], c[3]);
    }

    private void fill(float x, float y, float w, float h, float[] c) {
        r.quad(x, y, w, h, c[0], c[1], c[2], c[3]);
    }

    private void fill(float x, float y, float w, float h, float cr, float cg, float cb, float ca) {
        r.quad(x, y, w, h, cr, cg, cb, ca);
    }

    private void fill(float x, float y, float w, float h, float rad, float cr, float cg, float cb, float ca) {
        r.roundedRect(x, y, w, h, rad, cr, cg, cb, ca);
    }

    private void dim(float alpha) {
        r.quad(0, 0, lw, lh, 0.02f, 0.05f, 0.06f, alpha);
    }

    private void diamond(float cx, float cy, float rad, float[] c) {
        r.triangle(cx, cy - rad, cx + rad, cy, cx, cy + rad, c[0], c[1], c[2], c[3]);
        r.triangle(cx, cy - rad, cx, cy + rad, cx - rad, cy, c[0], c[1], c[2], c[3]);
    }

    private void diamond(float cx, float cy, float rad, float[] c, float alpha) {
        r.triangle(cx, cy - rad, cx + rad, cy, cx, cy + rad, c[0], c[1], c[2], alpha);
        r.triangle(cx, cy - rad, cx, cy + rad, cx - rad, cy, c[0], c[1], c[2], alpha);
    }

    /** Ornate dark glass panel with a gilded frame, soft sheen and corner motifs. */
    private void panel(float x, float y, float w, float h) {
        fill(x + 3f, y + 8f, w, h, 13f, 0f, 0f, 0f, 0.34f);
        fill(x + 1.5f, y + 4f, w - 3f, h, 11f, 0f, 0f, 0f, 0.26f);
        fill(x - 1.4f, y - 1.4f, w + 2.8f, h + 2.8f, 12f, 0.02f, 0.04f, 0.05f, 0.90f);
        fill(x, y, w, h, 11f, C_GOLD[0], C_GOLD[1], C_GOLD[2], 0.82f);
        r.roundedRectGradient(x + 1.7f, y + 1.7f, w - 3.4f, h - 3.4f, 9.4f,
                0.075f, 0.17f, 0.20f, 0.97f, 0.025f, 0.07f, 0.09f, 0.97f);
        r.roundedRect(x + 12f, y + 5f, w - 24f, Math.min(38f, h * 0.18f), 5f, 1f, 1f, 1f, 0.045f);
        float ix = x + 7f;
        float iy = y + 7f;
        float iw = w - 14f;
        float ih = h - 14f;
        fill(ix, iy, iw, 1.1f, C_GOLD[0], C_GOLD[1], C_GOLD[2], 0.22f);
        fill(ix, iy + ih - 1.1f, iw, 1.1f, C_GOLD[0], C_GOLD[1], C_GOLD[2], 0.16f);
        fill(ix, iy, 1.1f, ih, C_GOLD[0], C_GOLD[1], C_GOLD[2], 0.16f);
        fill(ix + iw - 1.1f, iy, 1.1f, ih, C_GOLD[0], C_GOLD[1], C_GOLD[2], 0.16f);
        float[][] corners = {{x, y, 1, 1}, {x + w, y, -1, 1}, {x, y + h, 1, -1}, {x + w, y + h, -1, -1}};
        for (float[] c : corners) {
            float cxp = c[0], cyp = c[1], sx = c[2], sy = c[3];
            float rx = cxp + sx * 17f;
            float ry = cyp + sy * 17f;
            diamond(rx, ry, 3.4f, C_GOLD_LIGHT, 0.9f);
            diamond(rx + sx * 8f, ry, 2f, C_GOLD_DIM, 0.8f);
            diamond(rx, ry + sy * 8f, 2f, C_GOLD_DIM, 0.8f);
        }
        diamond(x + w * 0.5f, y + h - 8f, 2.6f, C_GOLD, 0.6f);
    }

    /** Ornate heading with gold shadow, diamonds and tapered flourishes. */
    private void headingOrnament(String s, float cx, float y) {
        float w = r.textWidth(F_HEADING, s);
        float x = cx - w * 0.5f;
        float lhText = r.lineHeight(F_HEADING);
        float mid = y + lhText * 0.5f;
        r.text(F_HEADING, s, x + 2f, y + 2f, 0f, 0f, 0f, 0.55f);
        r.text(F_HEADING, s, x + 1f, y + 1f, 0.24f, 0.14f, 0.05f, 0.85f);
        r.text(F_HEADING, s, x, y, C_CREAM[0], C_CREAM[1], C_CREAM[2], C_CREAM[3]);
        float gap = 14f;
        float lineLen = 58f;
        diamond(x - gap, mid, 5f, C_GOLD);
        diamond(x + w + gap, mid, 5f, C_GOLD);
        drawFadedLine(x - gap - 8f - lineLen, mid, lineLen, 1.7f, false);
        drawFadedLine(x + w + gap + 8f, mid, lineLen, 1.7f, true);
        diamond(x - gap - 8f - lineLen, mid, 3f, C_GOLD_LIGHT, 0.9f);
        diamond(x + w + gap + 8f + lineLen, mid, 3f, C_GOLD_LIGHT, 0.9f);
        diamond(x - gap - 8f - lineLen * 0.45f, mid, 2f, C_GOLD_DIM, 0.85f);
        diamond(x + w + gap + 8f + lineLen * 0.45f, mid, 2f, C_GOLD_DIM, 0.85f);
        r.triangle(x - gap, mid - 6f, x - gap - 8f, mid - 12f, x - gap - 2f, mid - 2f,
                C_GOLD[0], C_GOLD[1], C_GOLD[2], 0.55f);
        r.triangle(x - gap, mid + 6f, x - gap - 8f, mid + 12f, x - gap - 2f, mid + 2f,
                C_GOLD[0], C_GOLD[1], C_GOLD[2], 0.45f);
        r.triangle(x + w + gap, mid - 6f, x + w + gap + 8f, mid - 12f, x + w + gap + 2f, mid - 2f,
                C_GOLD[0], C_GOLD[1], C_GOLD[2], 0.55f);
        r.triangle(x + w + gap, mid + 6f, x + w + gap + 8f, mid + 12f, x + w + gap + 2f, mid + 2f,
                C_GOLD[0], C_GOLD[1], C_GOLD[2], 0.45f);
    }

    private void textC(int font, String s, float cx, float y, float[] c) {
        float w = r.textWidth(font, s);
        r.text(font, s, cx - w * 0.5f, y, c[0], c[1], c[2], c[3]);
    }

    private void shadowTextC(int font, String s, float cx, float y, float[] c) {
        float w = r.textWidth(font, s);
        float x = cx - w * 0.5f;
        r.text(font, s, x + 2f, y + 2f, 0, 0, 0, 0.55f);
        r.text(font, s, x, y, c[0], c[1], c[2], c[3]);
    }

    private boolean button(float x, float y, float w, float h, String label, int style, boolean enabled) {
        boolean hovered = enabled && inside(x, y, w, h);
        float lift = hovered ? -1.5f : 0f;
        float bx = x;
        float by = y + lift;
        float pulse = 0.5f + 0.5f * (float) Math.sin(time * 2.0);
        if (!enabled) {
            fill(bx + 1f, by + 4f, w - 2f, h, 9f, 0f, 0f, 0f, 0.22f);
            fill(bx, by, w, h, 9f, C_DISABLED_BORDER[0], C_DISABLED_BORDER[1], C_DISABLED_BORDER[2], 0.9f);
            r.roundedRectGradient(bx + 1.5f, by + 1.5f, w - 3f, h - 3f, 7.5f,
                    0.09f, 0.14f, 0.16f, 0.95f, 0.05f, 0.08f, 0.09f, 0.95f);
            float fh = r.lineHeight(F_BODY);
            textC(F_BODY, label, bx + w * 0.5f, by + (h - fh) * 0.5f - 1f, C_DISABLED_TEXT);
            return false;
        }
        fill(bx + 1.5f, by + 4.5f, w - 3f, h, 10f, 0f, 0f, 0f, hovered ? 0.34f : 0.26f);
        if (hovered) {
            fill(bx - 3f, by - 3f, w + 6f, h + 6f, 11f,
                    C_GOLD_LIGHT[0], C_GOLD_LIGHT[1], C_GOLD_LIGHT[2], 0.09f);
        } else if (style == BTN_PRIMARY) {
            fill(bx - 3f, by - 3f, w + 6f, h + 6f, 11f,
                    0.30f, 0.88f, 0.68f, 0.06f + 0.035f * pulse);
        }
        float[] border = style == BTN_PRIMARY ? (hovered ? C_GOLD_LIGHT : C_GOLD)
                : (hovered ? C_GOLD_LIGHT : C_MENU_BTN_BORDER);
        fill(bx - 1.4f, by - 1.4f, w + 2.8f, h + 2.8f, 10f, 0.02f, 0.04f, 0.05f, 0.7f);
        fill(bx, by, w, h, 9f, border[0], border[1], border[2], border[3]);
        if (style == BTN_PRIMARY) {
            float[] top = hovered ? C_MENU_PLAY_TOP_HOVER : C_MENU_PLAY_TOP;
            float[] bot = hovered ? C_MENU_PLAY_BOTTOM_HOVER : C_MENU_PLAY_BOTTOM;
            r.roundedRectGradient(bx + 1.6f, by + 1.6f, w - 3.2f, h - 3.2f, 7.4f,
                    top[0], top[1], top[2], 1f, bot[0], bot[1], bot[2], 1f);
        } else {
            r.roundedRectGradient(bx + 1.6f, by + 1.6f, w - 3.2f, h - 3.2f, 7.4f,
                    C_MENU_BTN_TOP[0], C_MENU_BTN_TOP[1], C_MENU_BTN_TOP[2], 0.97f,
                    C_MENU_BTN_BOTTOM[0], C_MENU_BTN_BOTTOM[1], C_MENU_BTN_BOTTOM[2], 0.98f);
        }
        r.roundedRect(bx + 6f, by + 3.2f, w - 12f, Math.max(3f, h * 0.24f), 3.5f,
                1f, 1f, 1f, style == BTN_PRIMARY ? 0.16f : 0.09f);
        fill(bx + 9f, by + h - 5.6f, w - 18f, 1.2f, 0f, 0f, 0f, 0.24f);
        if (style == BTN_PRIMARY || hovered) {
            fill(bx + 12f, by + h - 8.2f, w - 24f, 1.1f, 0.95f, 0.85f, 0.62f, 0.28f);
            diamond(bx + 13f, by + h * 0.5f, 3.1f, C_GOLD_LIGHT);
            diamond(bx + w - 13f, by + h * 0.5f, 3.1f, C_GOLD_LIGHT);
        } else if (w >= 100f) {
            diamond(bx + 11f, by + h * 0.5f, 2.1f, C_GOLD_DIM, 0.55f);
            diamond(bx + w - 11f, by + h * 0.5f, 2.1f, C_GOLD_DIM, 0.55f);
        }
        float fh = r.lineHeight(F_BODY);
        float tw = r.textWidth(F_BODY, label);
        float tx = bx + (w - tw) * 0.5f;
        float ty = by + (h - fh) * 0.5f - 1f;
        r.text(F_BODY, label, tx + 1.5f, ty + 1.5f, 0f, 0f, 0f, 0.45f);
        float[] fg = style == BTN_PRIMARY ? C_WHITE_TEXT : (hovered ? C_WHITE_TEXT : C_TEXT);
        r.text(F_BODY, label, tx, ty, fg[0], fg[1], fg[2], fg[3]);
        if (hovered && mousePressed) {
            mousePressed = false;
            host.uiClick();
            return true;
        }
        return false;
    }

    /** Inline ornate slider: label on the left, gilded track in the middle, value chip on the right. */
    private int sliderRow(int id, float x, float y, float w, float labelW, float rowH,
                          String label, int value, int min, int max, String valueText) {
        float lineH = r.lineHeight(F_BODY);
        float smallH = r.lineHeight(F_SMALL);
        float cy = y + rowH * 0.5f;
        boolean rowHover = inside(x - 8f, y, w + 16f, rowH);
        if (rowHover) {
            fill(x - 8f, y + 2f, w + 16f, rowH - 4f, 8f, 1f, 1f, 1f, 0.035f);
        }
        r.text(F_BODY, label, x + 2f, cy - lineH * 0.5f - 0.5f, 0f, 0f, 0f, 0.45f);
        r.text(F_BODY, label, x, cy - lineH * 0.5f - 0.5f, C_TEXT[0], C_TEXT[1], C_TEXT[2], C_TEXT[3]);

        float valueW = 86f;
        float trackX = x + labelW;
        float trackW = Math.max(80f, w - labelW - valueW - 14f);
        float trackH = 8f;
        float trackY = cy - trackH * 0.5f;
        boolean hovered = inside(trackX - 10f, y, trackW + 20f, rowH);
        boolean justPressed = false;
        if (mousePressed && hovered) {
            activeSlider = id;
            mousePressed = false;
            justPressed = true;
            host.uiClick();
        }
        if (activeSlider == id && (mouseDown || justPressed)) {
            float t = (mouseX - trackX) / trackW;
            t = Math.max(0f, Math.min(1f, t));
            value = min + Math.round(t * (max - min));
            if (!mouseDown) {
                activeSlider = -1;
                settings.save();
            }
        }
        float t = (value - min) / (float) (max - min);
        float knobX = trackX + t * trackW;
        fill(trackX - 2.2f, trackY - 2.2f, trackW + 4.4f, trackH + 4.4f, (trackH + 4.4f) * 0.5f,
                0.01f, 0.03f, 0.04f, 0.65f);
        fill(trackX, trackY, trackW, trackH, trackH * 0.5f, C_TRACK);
        fill(trackX + 4f, trackY + 1.2f, trackW - 8f, 1.3f, 0f, 0f, 0f, 0.28f);
        if (t > 0f) {
            float fw = Math.min(trackW, Math.max(trackH, knobX - trackX));
            float[] fillCol = (activeSlider == id || hovered) ? C_TEAL_LIGHT : C_TEAL;
            fill(trackX, trackY, fw, trackH, trackH * 0.5f, fillCol[0], fillCol[1], fillCol[2], fillCol[3]);
            if (fw > 8f) fill(trackX + 3f, trackY + 1.3f, fw - 6f, 1.6f, 1f, 1f, 1f, 0.22f);
        }
        float kr = (activeSlider == id || hovered) ? 10.5f : 9f;
        if (activeSlider == id || hovered) {
            fill(knobX - kr - 4f, cy - kr - 4f, (kr + 4f) * 2f, (kr + 4f) * 2f, kr + 4f,
                    0.40f, 0.90f, 0.75f, 0.15f);
        }
        fill(knobX - kr, cy - kr, kr * 2f, kr * 2f, kr, C_GOLD_LIGHT);
        fill(knobX - kr + 2.2f, cy - kr + 2.2f, (kr - 2.2f) * 2f, (kr - 2.2f) * 2f, kr - 2.2f,
                0.95f, 0.97f, 0.95f, 1f);
        fill(knobX - kr + 4f, cy - kr + 4f, (kr - 4f) * 2f, (kr - 4f) * 2f, kr - 4f,
                C_TEAL[0], C_TEAL[1], C_TEAL[2], 1f);
        fill(knobX - 3f, cy - kr + 4f, 6f, 2.2f, 1.1f, 1f, 1f, 1f, 0.5f);

        float pillX = x + w - valueW;
        float pillW = valueW - 6f;
        fill(pillX - 1.2f, cy - 12.2f, pillW + 2.4f, 24.4f, 12f,
                C_GOLD[0], C_GOLD[1], C_GOLD[2], 0.40f);
        r.roundedRectGradient(pillX, cy - 11f, pillW, 22f, 11f,
                0.07f, 0.15f, 0.17f, 0.92f, 0.03f, 0.08f, 0.09f, 0.96f);
        float vw = r.textWidth(F_SMALL, valueText);
        r.text(F_SMALL, valueText, pillX + (pillW - vw) * 0.5f, cy - smallH * 0.5f,
                C_ACCENT[0], C_ACCENT[1], C_ACCENT[2], C_ACCENT[3]);
        return value;
    }

    private boolean toggle(float x, float y, float w, float h, String label, boolean on) {
        float lineH = r.lineHeight(F_BODY);
        float bw = 86f;
        float bh = 28f;
        float bx = x + w - bw;
        float by = y + (h - bh) * 0.5f;
        boolean hovered = inside(bx, by, bw, bh);
        r.text(F_BODY, label, x + 2f, y + (h - lineH) * 0.5f - 0.5f, 0f, 0f, 0f, 0.45f);
        r.text(F_BODY, label, x, y + (h - lineH) * 0.5f - 0.5f, C_TEXT[0], C_TEXT[1], C_TEXT[2], C_TEXT[3]);
        fill(bx - 1.4f, by - 1.4f, bw + 2.8f, bh + 2.8f, 15f, 0.02f, 0.04f, 0.05f, 0.70f);
        float[] border = on ? (hovered ? C_GOLD_LIGHT : C_GOLD)
                : (hovered ? C_GOLD_LIGHT : C_MENU_BTN_BORDER);
        fill(bx, by, bw, bh, 14f, border[0], border[1], border[2], border[3]);
        if (on) {
            float[] top = hovered ? C_MENU_PLAY_TOP_HOVER : C_MENU_PLAY_TOP;
            float[] bot = hovered ? C_MENU_PLAY_BOTTOM_HOVER : C_MENU_PLAY_BOTTOM;
            r.roundedRectGradient(bx + 1.5f, by + 1.5f, bw - 3f, bh - 3f, 12.5f,
                    top[0], top[1], top[2], 1f, bot[0], bot[1], bot[2], 1f);
        } else {
            r.roundedRectGradient(bx + 1.5f, by + 1.5f, bw - 3f, bh - 3f, 12.5f,
                    C_MENU_BTN_TOP[0], C_MENU_BTN_TOP[1], C_MENU_BTN_TOP[2], 0.97f,
                    C_MENU_BTN_BOTTOM[0], C_MENU_BTN_BOTTOM[1], C_MENU_BTN_BOTTOM[2], 0.98f);
        }
        r.roundedRect(bx + 6f, by + 3.2f, bw - 12f, 6f, 3f, 1f, 1f, 1f, on ? 0.16f : 0.09f);
        diamond(bx + 11f, by + bh * 0.5f, 2.6f, on ? C_GOLD_LIGHT : C_GOLD_DIM, on ? 1f : 0.7f);
        diamond(bx + bw - 11f, by + bh * 0.5f, 2.6f, on ? C_GOLD_LIGHT : C_GOLD_DIM, on ? 1f : 0.7f);
        float sh = r.lineHeight(F_SMALL);
        textC(F_SMALL, on ? "ON" : "OFF", bx + bw * 0.5f, by + (bh - sh) * 0.5f, on ? C_WHITE_TEXT : C_TEXT);
        if (hovered && mousePressed) {
            mousePressed = false;
            host.uiClick();
            return true;
        }
        return false;
    }

    /** Ornate gold frame with corner flourishes and edge ornaments for the main menu scene. */
    private void screenFrame() {
        float m = 14f;
        float x = m, y = m, w = lw - m * 2f, h = lh - m * 2f;
        // Soft dark edge shadow behind the gold frame.
        fill(x - 3f, y - 3f, w + 6f, 3f, 0f, 0f, 0f, 0.28f);
        fill(x - 3f, y + h, w + 6f, 3f, 0f, 0f, 0f, 0.28f);
        fill(x - 3f, y - 3f, 3f, h + 6f, 0f, 0f, 0f, 0.28f);
        fill(x + w, y - 3f, 3f, h + 6f, 0f, 0f, 0f, 0.28f);
        // Main double gold frame.
        float[] line = rgb(0xd8b577, 0.78f);
        fill(x, y, w, 2.2f, line);
        fill(x, y + h - 2.2f, w, 2.2f, line);
        fill(x, y, 2.2f, h, line);
        fill(x + w - 2.2f, y, 2.2f, h, line);
        float[] inner = rgb(0xd8b577, 0.30f);
        fill(x + 6f, y + 6f, w - 12f, 1.2f, inner);
        fill(x + 6f, y + h - 7.2f, w - 12f, 1.2f, inner);
        fill(x + 6f, y + 6f, 1.2f, h - 12f, inner);
        fill(x + w - 7.2f, y + 6f, 1.2f, h - 12f, inner);
        // Corner brackets.
        float len = 58f;
        float t = 3f;
        float[][] corners = {{x, y, 1, 1}, {x + w, y, -1, 1}, {x, y + h, 1, -1}, {x + w, y + h, -1, -1}};
        for (float[] c : corners) {
            float cxp = c[0], cyp = c[1], sx = c[2], sy = c[3];
            fill(Math.min(cxp, cxp + sx * len), cyp - (sy < 0 ? t : 0), len, t, C_GOLD);
            fill(cxp - (sx < 0 ? t : 0), Math.min(cyp, cyp + sy * len), t, len, C_GOLD);
            // Inner shorter bracket.
            float off = 8f;
            float len2 = 30f;
            float ax = cxp - sx * off;
            float ay = cyp - sy * off;
            fill(Math.min(ax, ax + sx * len2), ay - (sy < 0 ? 1.6f : 0f), len2, 1.6f, C_GOLD_LINE);
            fill(ax - (sx < 0 ? 1.6f : 0f), Math.min(ay, ay + sy * len2), 1.6f, len2, C_GOLD_LINE);
            // Corner rosette.
            float rx = cxp + sx * 21f;
            float ry = cyp + sy * 21f;
            fill(rx - 8f, ry - 8f, 16f, 16f, 8f, C_GOLD);
            fill(rx - 6f, ry - 6f, 12f, 12f, 6f, 0.04f, 0.09f, 0.10f, 0.95f);
            diamond(rx, ry, 4f, C_GOLD_LIGHT);
            diamond(rx - sx * 15f, ry - sy * 15f, 3f, C_GOLD_LIGHT, 0.9f);
            // Scroll leaves along the top edge and side edge.
            for (int i = 0; i < 3; i++) {
                float d = 42f + i * 17f;
                float px = cxp + sx * d;
                float py = cyp + sy * 11f;
                r.triangle(px, py, px + sx * 13f, py - sy * 1.5f, px + sx * 4f, py + sy * 5f,
                        C_GOLD[0], C_GOLD[1], C_GOLD[2], 0.72f - i * 0.16f);
                diamond(px + sx * 16f, py, 2.2f, C_GOLD_LIGHT, 0.85f - i * 0.18f);
                float qx = cxp + sx * 11f;
                float qy = cyp + sy * d;
                r.triangle(qx, qy, qx - sx * 1.5f, qy + sy * 13f, qx + sx * 5f, qy + sy * 4f,
                        C_GOLD[0], C_GOLD[1], C_GOLD[2], 0.72f - i * 0.16f);
                diamond(qx, qy + sy * 16f, 2.2f, C_GOLD_LIGHT, 0.85f - i * 0.18f);
            }
            // Diagonal filigree leaves pointing into the scene.
            for (int i = 0; i < 3; i++) {
                float d = 34f + i * 15f;
                float px = cxp + sx * d;
                float py = cyp + sy * d;
                float a = 0.50f - i * 0.12f;
                r.triangle(px, py, px + sx * 12f, py - sy * 3f, px + sx * 3f, py + sy * 12f,
                        C_GOLD_LIGHT[0], C_GOLD_LIGHT[1], C_GOLD_LIGHT[2], a);
            }
        }
        // Small edge ornaments at the middle of each side.
        float cx = lw * 0.5f;
        float topY = y + 4f;
        fill(cx - 44f, topY - 0.7f, 32f, 1.4f, C_GOLD_LINE);
        fill(cx + 12f, topY - 0.7f, 32f, 1.4f, C_GOLD_LINE);
        diamond(cx, topY, 4.2f, C_GOLD_LIGHT);
        float botY = y + h - 4f;
        fill(cx - 44f, botY - 0.7f, 32f, 1.4f, C_GOLD_LINE);
        fill(cx + 12f, botY - 0.7f, 32f, 1.4f, C_GOLD_LINE);
        diamond(cx, botY, 4.2f, C_GOLD_LIGHT);
        float midY = lh * 0.5f;
        for (int side = -1; side <= 1; side += 2) {
            float ex = side < 0 ? x + 4f : x + w - 4f;
            fill(ex - 0.7f, midY - 44f, 1.4f, 32f, C_GOLD_LINE);
            fill(ex - 0.7f, midY + 12f, 1.4f, 32f, C_GOLD_LINE);
            diamond(ex, midY, 4.2f, C_GOLD_LIGHT);
        }
    }

    /** Fantasy crest above the title: gold wings around an emerald crystal. */
    private void emblem(float cx, float cy, float s) {
        // Gold wings.
        for (int side = -1; side <= 1; side += 2) {
            float base = cx + side * 32f * s;
            r.triangle(base, cy - 5f * s, base + side * 46f * s, cy - 24f * s, base + side * 12f * s, cy + 2f * s,
                    C_GOLD[0], C_GOLD[1], C_GOLD[2], C_GOLD[3]);
            r.triangle(base + side * 6f * s, cy + 2f * s, base + side * 54f * s, cy - 10f * s, base + side * 18f * s, cy + 11f * s,
                    C_GOLD_DIM[0], C_GOLD_DIM[1], C_GOLD_DIM[2], C_GOLD_DIM[3]);
            r.triangle(base + side * 14f * s, cy + 8f * s, base + side * 38f * s, cy + 16f * s, base + side * 6f * s, cy + 16f * s,
                    C_GOLD_DIM[0], C_GOLD_DIM[1], C_GOLD_DIM[2], C_GOLD_DIM[3]);
            diamond(base + side * 50f * s, cy - 20f * s, 3.5f * s, C_GOLD_LIGHT);
            diamond(base + side * 30f * s, cy + 14f * s, 2.5f * s, C_GOLD);
        }
        // Crest diamond frame.
        diamond(cx, cy, 28f * s, C_GOLD);
        diamond(cx, cy, 23.5f * s, C_PANEL);
        // Emerald crystal with facets.
        diamond(cx, cy, 17f * s, C_EMERALD);
        r.triangle(cx, cy - 17f * s, cx - 12f * s, cy, cx, cy, 0.72f, 0.95f, 0.84f, 1f);
        r.triangle(cx, cy - 17f * s, cx + 12f * s, cy, cx, cy, 0.35f, 0.82f, 0.68f, 1f);
        r.triangle(cx - 12f * s, cy, cx, cy + 17f * s, cx, cy, C_GREEN_DARK[0], C_GREEN_DARK[1], C_GREEN_DARK[2], 1f);
        r.triangle(cx + 12f * s, cy, cx, cy + 17f * s, cx, cy, 0.16f, 0.68f, 0.56f, 1f);
        r.quad(cx - 1.5f * s, cy - 38f * s, 3f * s, 8f * s, C_GOLD[0], C_GOLD[1], C_GOLD[2], C_GOLD[3]);
        diamond(cx, cy + 37f * s, 5f * s, C_GOLD_LIGHT);
    }

    /** Smooth vertical fade from alpha a0 at y0 to alpha a1 at y1. */
    private void verticalFade(float y0, float y1, float a0, float a1) {
        int steps = 48;
        float h = (y1 - y0) / steps;
        for (int i = 0; i < steps; i++) {
            float t = (i + 0.5f) / steps;
            float a = a0 + (a1 - a0) * t;
            float ya = y0 + i * h;
            float yb = y0 + (i + 1) * h;
            r.quad(0, ya, lw, yb - ya, 0, 0, 0, a);
        }
    }

    private static float fract(float v) {
        return v - (float) Math.floor(v);
    }

    /** Animated paint-over details for the main menu scene: light rays, birds, leaves and fireflies. */
    private void drawMenuSceneEffects() {
        float t = (float) time;

        // Soft sun rays fanning down from the bright sky.
        float ox = lw * 0.46f;
        float oy = lh * 0.24f;
        for (int i = 0; i < 7; i++) {
            float ang = 0.52f + i * 0.19f + (float) Math.sin(t * 0.25f + i * 1.3f) * 0.03f;
            float spread = 0.035f + 0.012f * (i % 3);
            float len = lh * 1.0f;
            float pulse = 0.55f + 0.45f * (float) Math.sin(t * 0.35f + i * 1.7f);
            float a = 0.024f * pulse;
            r.triangle(ox, oy,
                    ox + (float) Math.cos(ang - spread) * len, oy + (float) Math.sin(ang - spread) * len,
                    ox + (float) Math.cos(ang + spread) * len, oy + (float) Math.sin(ang + spread) * len,
                    1f, 0.88f, 0.64f, a);
        }

        // Distant birds gliding across the sky.
        float[][] birds = {{0.12f, 0.18f, 1.0f}, {0.72f, 0.22f, 0.8f}, {0.82f, 0.14f, 0.65f}, {0.32f, 0.11f, 0.55f}};
        for (int i = 0; i < birds.length; i++) {
            float span = lw * 1.12f;
            float bx = ((birds[i][0] + t * 0.005f * birds[i][2]) % 1f) * span - lw * 0.06f;
            float by = lh * birds[i][1] + (float) Math.sin(t * 0.5f + i * 1.9f) * 7f;
            float wing = (5f + 2.5f * birds[i][2]) * (0.75f + 0.25f * (float) Math.sin(t * 6f + i));
            float a = 0.45f * birds[i][2] + 0.15f;
            r.triangle(bx - wing, by - 1.5f, bx, by, bx - wing * 0.45f, by + 2.5f, 0.16f, 0.17f, 0.22f, a);
            r.triangle(bx + wing, by - 1.5f, bx, by, bx + wing * 0.45f, by + 2.5f, 0.16f, 0.17f, 0.22f, a);
        }

        // Drifting warm leaves and petals.
        for (int i = 0; i < 14; i++) {
            float s1 = fract((float) Math.sin((i + 1) * 12.9898f) * 43758.5453f);
            float s2 = fract((float) Math.sin((i + 3) * 78.233f) * 12345.678f);
            float s3 = fract((float) Math.sin((i + 5) * 39.425f) * 5678.123f);
            float speed = 0.018f + s3 * 0.022f;
            float px = fract(s1 + t * speed) * (lw + 80f) - 40f;
            float py = fract(s2 + t * speed * 0.55f) * (lh + 60f) - 30f
                    + (float) Math.sin(t * 0.9f + i) * 12f;
            float size = 2.5f + s3 * 3f;
            float cr = 0.95f;
            float cg = 0.72f + s3 * 0.16f;
            float cb = 0.32f + s3 * 0.18f;
            float a = 0.32f + 0.28f * ((float) Math.sin(t * 1.6f + i * 2.3f) + 1f) * 0.5f;
            r.triangle(px, py, px + size * 1.8f, py - size * 0.6f, px + size * 0.9f, py + size * 1.1f,
                    cr, cg, cb, a);
            r.triangle(px, py, px - size * 0.8f, py - size * 0.7f, px + size * 0.4f, py + size * 0.4f,
                    cr * 0.8f, cg * 0.8f, cb * 0.8f, a * 0.8f);
        }

        // Floating golden motes and fireflies rising through the scene.
        for (int i = 0; i < 46; i++) {
            float s1 = fract((float) Math.sin((i + 11) * 12.9898f) * 43758.5453f);
            float s2 = fract((float) Math.sin((i + 17) * 78.233f) * 12345.678f);
            float s3 = fract((float) Math.sin((i + 23) * 39.425f) * 5678.123f);
            float speed = 0.006f + s3 * 0.018f;
            float phase = fract(s2 + t * speed);
            float px = s1 * lw + (float) Math.sin(t * (0.35f + s3 * 0.6f) + i * 1.7f) * (18f + s3 * 26f);
            float py = lh * (1.03f - phase * 1.06f) + (float) Math.cos(t * 0.5f + i) * 6f;
            float twinkle = 0.5f + 0.5f * (float) Math.sin(t * (1.1f + s3 * 1.8f) + i * 2.3f);
            float size = 1.2f + s3 * 2.2f;
            float a = (0.22f + 0.5f * twinkle) * (0.35f + 0.65f * (float) Math.sin(phase * Math.PI));
            fill(px - size * 3f, py - size * 3f, size * 6f, size * 6f, size * 3f,
                    1f, 0.88f, 0.55f, a * 0.10f);
            fill(px - size, py - size, size * 2f, size * 2f, size,
                    1f, 0.92f, 0.68f, a);
        }
    }

    private void menuVignette() {
        int strips = 12;
        float maxA = 0.26f;
        for (int i = 0; i < strips; i++) {
            float t = 1f - (i + 0.5f) / strips;
            float w = lw * 0.16f / strips;
            float a = maxA * t * t;
            r.quad(i * w, 0, w, lh, 0.02f, 0.03f, 0.05f, a);
            r.quad(lw - (i + 1) * w, 0, w, lh, 0.02f, 0.03f, 0.05f, a);
        }
    }

    private void drawMainMenu(PerformanceMonitor stats) {
        float cx = lw * 0.5f;
        drawMenuSceneEffects();
        // Soft fades so the title and buttons stay readable over the scene.
        menuVignette();
        verticalFade(0f, lh * 0.38f, 0.24f, 0f);
        verticalFade(lh * 0.58f, lh, 0f, 0.36f);
        screenFrame();

        drawMenuTitle(cx);

        float bw = 390f;
        float bh = 58f;
        float gap = 14f;
        float bx = cx - bw * 0.5f;
        float by = lh * 0.505f;
        if (menuButton(bx, by, bw, bh, "Play", ICON_PLAY, true)) {
            serversRoot = Screen.MAIN_MENU;
            setScreen(Screen.SERVERS);
        }
        by += bh + gap;
        if (menuButton(bx, by, bw, bh, "Options", ICON_OPTIONS, false)) {
            optionsRoot = Screen.MAIN_MENU;
            setScreen(Screen.OPTIONS);
        }
        by += bh + gap;
        if (menuButton(bx, by, bw, bh, "Quit", ICON_QUIT, false)) {
            host.quitGame();
            return;
        }

        drawMenuFooter(cx, stats);
    }

    private void drawMenuTitle(float cx) {
        float emblemY = lh * 0.125f;
        float pulse = 0.5f + 0.5f * (float) Math.sin(time * 1.3);
        // Soft warm aura behind the crest.
        for (int i = 0; i < 4; i++) {
            float rad = 78f - i * 14f;
            fill(cx - rad, emblemY - rad * 0.8f, rad * 2f, rad * 1.6f, rad * 0.8f,
                    1f, 0.85f, 0.55f, 0.018f + 0.012f * pulse);
        }
        // Twinkling sparkles around the crest.
        float[] angles = {-2.55f, -0.6f, 0.35f, 2.75f, 3.65f, 5.55f};
        for (int i = 0; i < angles.length; i++) {
            float tw = 0.5f + 0.5f * (float) Math.sin(time * 2.1f + i * 1.9f);
            float rad = 64f + (i % 3) * 11f;
            float sx = cx + (float) Math.cos(angles[i]) * rad;
            float sy = emblemY + (float) Math.sin(angles[i]) * rad * 0.55f;
            sparkle(sx, sy, 3.2f + 2f * tw, 0.30f + 0.55f * tw);
        }
        emblem(cx, emblemY, 1.22f);

        String title = "NEBULARPG";
        float titleY = lh * 0.198f;
        float tw = r.textWidth(F_TITLE, title);
        float tx = cx - tw * 0.5f;
        // Warm outer glow.
        float glow = 0.08f + 0.05f * pulse;
        float[] gx = {-4f, 0f, 4f, -4f, 0f, 4f};
        float[] gy = {-4f, -4f, -4f, 4f, 4f, 4f};
        for (int i = 0; i < gx.length; i++) {
            r.text(F_TITLE, title, tx + gx[i], titleY + gy[i], 1f, 0.82f, 0.44f, glow);
        }
        // Deep shadow and gilded layers.
        r.text(F_TITLE, title, tx + 5f, titleY + 6f, 0f, 0f, 0f, 0.5f);
        r.text(F_TITLE, title, tx + 2.5f, titleY + 3f, 0.16f, 0.09f, 0.03f, 0.95f);
        r.text(F_TITLE, title, tx, titleY, C_MENU_GOLD_MAIN[0], C_MENU_GOLD_MAIN[1], C_MENU_GOLD_MAIN[2], 1f);
        r.text(F_TITLE, title, tx - 1.2f, titleY - 1.2f,
                C_MENU_GOLD_LIGHT[0], C_MENU_GOLD_LIGHT[1], C_MENU_GOLD_LIGHT[2], 0.32f);
        float midY = titleY + r.lineHeight(F_TITLE) * 0.52f;
        drawTitleFlourish(tx - 26f, midY, -1f);
        drawTitleFlourish(tx + tw + 26f, midY, 1f);

        // Subtitle ribbon.
        String sub = "VERSION " + version.toUpperCase(Locale.ROOT) + "  ·  VOXEL RPG REALM";
        float subW = r.textWidth(F_SMALL, sub);
        float subY = titleY + r.lineHeight(F_TITLE) + 2f;
        float rw = subW + 52f;
        float rh = r.lineHeight(F_SMALL) + 12f;
        float rx = cx - rw * 0.5f;
        float ry = subY - 5f;
        fill(rx - 1.2f, ry - 1.2f, rw + 2.4f, rh + 2.4f, 10f,
                C_GOLD[0], C_GOLD[1], C_GOLD[2], 0.55f);
        r.roundedRectGradient(rx, ry, rw, rh, 9f,
                0.05f, 0.11f, 0.13f, 0.64f, 0.02f, 0.05f, 0.07f, 0.76f);
        r.roundedRect(rx + 4f, ry + 2.5f, rw - 8f, rh * 0.36f, 4f, 1f, 1f, 1f, 0.07f);
        fill(rx + 14f, ry + 3f, rw - 28f, 1f, C_GOLD[0], C_GOLD[1], C_GOLD[2], 0.24f);
        diamond(rx + 15f, ry + rh * 0.5f, 3.2f, C_GOLD_LIGHT);
        diamond(rx + rw - 15f, ry + rh * 0.5f, 3.2f, C_GOLD_LIGHT);
        textC(F_SMALL, sub, cx, subY, C_CREAM);

        // Ornament line under the subtitle.
        float oy = ry + rh + 15f;
        float lineW = Math.min(250f, tw * 0.46f);
        drawFadedLine(cx - 14f - lineW, oy, lineW, 1.6f, true);
        drawFadedLine(cx + 14f, oy, lineW, 1.6f, false);
        diamond(cx, oy, 4.6f, C_GOLD_LIGHT);
        diamond(cx - 17f, oy, 2.2f, C_GOLD_DIM, 0.8f);
        diamond(cx + 17f, oy, 2.2f, C_GOLD_DIM, 0.8f);
    }

    private void drawTitleFlourish(float x, float y, float dir) {
        float len = 96f;
        float seg = len / 4f;
        for (int i = 0; i < 4; i++) {
            float sx = x + dir * i * seg;
            float a = 0.58f - i * 0.11f;
            fill(dir > 0 ? sx : sx - seg, y - 0.9f, seg, 1.8f,
                    C_GOLD[0], C_GOLD[1], C_GOLD[2], a);
        }
        diamond(x + dir * 8f, y, 2.8f, C_GOLD_LIGHT);
        diamond(x + dir * len, y, 4.2f, C_GOLD_LIGHT, 0.9f);
        r.triangle(x + dir * 18f, y - 4f, x + dir * 46f, y - 13f, x + dir * 26f, y - 1f,
                C_GOLD[0], C_GOLD[1], C_GOLD[2], 0.55f);
        r.triangle(x + dir * 18f, y + 4f, x + dir * 46f, y + 13f, x + dir * 26f, y + 1f,
                C_GOLD[0], C_GOLD[1], C_GOLD[2], 0.45f);
        diamond(x + dir * 51f, y - 11f, 2.2f, C_GOLD_LIGHT, 0.8f);
        diamond(x + dir * 51f, y + 11f, 2.2f, C_GOLD_LIGHT, 0.7f);
    }

    private void drawFadedLine(float x, float y, float w, float h, boolean fadeLeft) {
        int seg = 4;
        float sw = w / seg;
        for (int i = 0; i < seg; i++) {
            float t = fadeLeft ? 1f - (i + 0.5f) / seg : 1f - ((seg - 1 - i) + 0.5f) / seg;
            float a = 0.10f + 0.60f * t;
            fill(x + i * sw, y - h * 0.5f, sw, h, C_GOLD[0], C_GOLD[1], C_GOLD[2], a);
        }
    }

    private void sparkle(float x, float y, float rad, float alpha) {
        float w = rad * 0.26f;
        float[] c = C_MENU_GOLD_LIGHT;
        r.triangle(x, y - rad, x + w, y, x - w, y, c[0], c[1], c[2], alpha);
        r.triangle(x, y + rad, x + w, y, x - w, y, c[0], c[1], c[2], alpha * 0.9f);
        r.triangle(x - rad, y, x, y - w, x, y + w, c[0], c[1], c[2], alpha);
        r.triangle(x + rad, y, x, y - w, x, y + w, c[0], c[1], c[2], alpha * 0.9f);
        fill(x - rad * 0.22f, y - rad * 0.22f, rad * 0.44f, rad * 0.44f, rad * 0.22f,
                1f, 0.97f, 0.82f, alpha * 0.8f);
    }

    private boolean menuButton(float x, float y, float w, float h, String label, int icon, boolean primary) {
        boolean hovered = inside(x, y, w, h);
        float lift = hovered ? -2f : 0f;
        float bx = x;
        float by = y + lift;
        float pulse = 0.5f + 0.5f * (float) Math.sin(time * 2.0);
        // Drop shadow and glow.
        fill(bx + 2f, by + 7f, w - 4f, h, 11f, 0f, 0f, 0f, hovered ? 0.42f : 0.30f);
        if (primary) {
            fill(bx - 4f, by - 4f, w + 8f, h + 8f, 13f, 0.30f, 0.88f, 0.68f,
                    0.06f + 0.045f * pulse + (hovered ? 0.05f : 0f));
        } else if (hovered) {
            fill(bx - 4f, by - 4f, w + 8f, h + 8f, 13f, 0.92f, 0.80f, 0.55f, 0.10f);
        }
        float[] border = primary ? (hovered ? C_GOLD_LIGHT : C_GOLD)
                : (hovered ? C_GOLD_LIGHT : C_MENU_BTN_BORDER);
        fill(bx - 1.6f, by - 1.6f, w + 3.2f, h + 3.2f, 12f, 0.02f, 0.04f, 0.05f, 0.75f);
        fill(bx, by, w, h, 11f, border[0], border[1], border[2], border[3]);
        if (primary) {
            float[] top = hovered ? C_MENU_PLAY_TOP_HOVER : C_MENU_PLAY_TOP;
            float[] bot = hovered ? C_MENU_PLAY_BOTTOM_HOVER : C_MENU_PLAY_BOTTOM;
            r.roundedRectGradient(bx + 1.8f, by + 1.8f, w - 3.6f, h - 3.6f, 9.2f,
                    top[0], top[1], top[2], 1f, bot[0], bot[1], bot[2], 1f);
        } else {
            r.roundedRectGradient(bx + 1.8f, by + 1.8f, w - 3.6f, h - 3.6f, 9.2f,
                    C_MENU_BTN_TOP[0], C_MENU_BTN_TOP[1], C_MENU_BTN_TOP[2], 0.97f,
                    C_MENU_BTN_BOTTOM[0], C_MENU_BTN_BOTTOM[1], C_MENU_BTN_BOTTOM[2], 0.98f);
        }
        // Glass highlight across the top and a dark inner bottom edge.
        r.roundedRect(bx + 7f, by + 3.8f, w - 14f, h * 0.28f, 4f, 1f, 1f, 1f, primary ? 0.16f : 0.10f);
        fill(bx + 10f, by + h - 6.2f, w - 20f, 1.4f, 0f, 0f, 0f, 0.25f);
        if (primary || hovered) {
            fill(bx + 14f, by + h - 9f, w - 28f, 1.2f, 0.95f, 0.85f, 0.62f, 0.32f);
        }
        float cy = by + h * 0.5f;
        // Gold end ornaments.
        if (primary || hovered) {
            diamond(bx + 17f, cy, 3.8f, C_GOLD_LIGHT);
            diamond(bx + w - 17f, cy, 3.8f, C_GOLD_LIGHT);
            fill(bx + 25f, cy - 0.7f, 13f, 1.4f, C_GOLD_LIGHT[0], C_GOLD_LIGHT[1], C_GOLD_LIGHT[2], 0.55f);
            fill(bx + w - 38f, cy - 0.7f, 13f, 1.4f, C_GOLD_LIGHT[0], C_GOLD_LIGHT[1], C_GOLD_LIGHT[2], 0.55f);
        } else {
            diamond(bx + 18f, cy, 2.6f, C_GOLD_DIM, 0.7f);
            diamond(bx + w - 18f, cy, 2.6f, C_GOLD_DIM, 0.7f);
        }
        // Icon medallion.
        float ix = bx + 48f;
        float ring = 16f;
        fill(ix - ring, cy - ring, ring * 2f, ring * 2f, ring, C_GOLD[0], C_GOLD[1], C_GOLD[2], 0.95f);
        r.roundedRectGradient(ix - ring + 2f, cy - ring + 2f, (ring - 2f) * 2f, (ring - 2f) * 2f, ring - 2f,
                0.07f, 0.16f, 0.18f, 0.98f, 0.02f, 0.07f, 0.08f, 0.98f);
        fill(ix - ring + 3.5f, cy - ring + 4.2f, (ring - 3.5f) * 2f, 5f, 2.5f, 1f, 1f, 1f, 0.08f);
        drawMenuIcon(icon, ix, cy);
        // Label.
        float textY = by + (h - r.lineHeight(F_HEADING)) * 0.5f - 1f;
        float tw = r.textWidth(F_HEADING, label);
        float lx = bx + (w - tw) * 0.5f + 4f;
        r.text(F_HEADING, label, lx + 2f, textY + 2f, 0f, 0f, 0f, hovered ? 0.55f : 0.45f);
        float[] textCol = primary || hovered ? C_WHITE_TEXT : C_CREAM;
        r.text(F_HEADING, label, lx, textY, textCol[0], textCol[1], textCol[2], textCol[3]);
        if (hovered && mousePressed) {
            mousePressed = false;
            host.uiClick();
            return true;
        }
        return false;
    }

    private void drawMenuIcon(int icon, float ix, float iy) {
        float[] c = C_GOLD_LIGHT;
        if (icon == ICON_PLAY) {
            r.triangle(ix - 4f, iy - 7f, ix + 8f, iy, ix - 4f, iy + 7f, 0f, 0f, 0f, 0.35f);
            r.triangle(ix - 5f, iy - 8f, ix + 9f, iy, ix - 5f, iy + 8f, c[0], c[1], c[2], 1f);
            r.triangle(ix - 2f, iy - 4f, ix + 4f, iy, ix - 2f, iy + 1f, 1f, 1f, 1f, 0.35f);
        } else if (icon == ICON_OPTIONS) {
            float[] ys = {iy - 6f, iy, iy + 6f};
            float[] knobs = {ix + 3f, ix - 4f, ix + 1f};
            for (int i = 0; i < 3; i++) {
                fill(ix - 9f, ys[i] - 1.1f, 18f, 2.2f, 1.1f, c[0], c[1], c[2], 0.85f);
                fill(knobs[i] - 3.1f, ys[i] - 3.1f, 6.2f, 6.2f, 3.1f, c[0], c[1], c[2], 0.98f);
                fill(knobs[i] - 1.5f, ys[i] - 1.5f, 3f, 3f, 1.5f, 0.04f, 0.10f, 0.12f, 1f);
            }
        } else {
            fill(ix - 9f, iy - 8f, 2f, 16f, 1f, c[0], c[1], c[2], 0.9f);
            fill(ix - 9f, iy - 8f, 9f, 2f, 1f, c[0], c[1], c[2], 0.9f);
            fill(ix - 9f, iy + 6f, 9f, 2f, 1f, c[0], c[1], c[2], 0.9f);
            fill(ix - 3f, iy - 1f, 8f, 2f, 1f, c[0], c[1], c[2], 0.9f);
            r.triangle(ix + 4f, iy - 4.5f, ix + 10f, iy, ix + 4f, iy + 4.5f, c[0], c[1], c[2], 1f);
        }
    }

    private void drawMenuFooter(float cx, PerformanceMonitor stats) {
        float fw = Math.min(620f, lw - 120f);
        float fh = 54f;
        float fx = cx - fw * 0.5f;
        float fy = lh - 24f - fh;
        fill(fx - 1.2f, fy - 1.2f, fw + 2.4f, fh + 2.4f, 12f,
                C_GOLD[0], C_GOLD[1], C_GOLD[2], 0.55f);
        r.roundedRectGradient(fx, fy, fw, fh, 11f,
                0.05f, 0.11f, 0.13f, 0.62f, 0.02f, 0.05f, 0.07f, 0.74f);
        r.roundedRect(fx + 5f, fy + 3f, fw - 10f, fh * 0.34f, 4f, 1f, 1f, 1f, 0.05f);
        fill(fx + 16f, fy + 5f, fw - 32f, 1f, C_GOLD[0], C_GOLD[1], C_GOLD[2], 0.28f);
        fill(fx + 16f, fy + fh - 6f, fw - 32f, 1f, C_GOLD[0], C_GOLD[1], C_GOLD[2], 0.20f);
        diamond(fx + 12f, fy + fh * 0.5f, 3.2f, C_GOLD_LIGHT, 0.9f);
        diamond(fx + fw - 12f, fy + fh * 0.5f, 3.2f, C_GOLD_LIGHT, 0.9f);
        shadowTextC(F_SMALL, "Press F3 for performance stats", cx, fy + 8f, C_HINT);
        if (stats != null) {
            double load = stats.getCpuLoadPercent();
            String loadText = load < 0 ? "N/A" : String.format(Locale.ROOT, "%.1f%%", load);
            String line = "CPU " + loadText + "  ·  FPS " + String.format(Locale.ROOT, "%.0f", stats.getFps())
                    + "  ·  " + String.format(Locale.ROOT, "%.1f ms", stats.getFrameMs());
            shadowTextC(F_SMALL, line, cx, fy + 27f, C_SUBTITLE);
        }
    }

    private void drawPause() {
        dim(0.58f);
        float cx = lw * 0.5f;
        float headH = r.lineHeight(F_HEADING);
        boolean showAdmin = multiplayer.hasAdminAccess();
        int buttonCount = showAdmin ? 4 : 3;
        float pw = 460f;
        float bh = 42f;
        float gap = 10f;
        float ph = 22f + headH + 18f + buttonCount * bh + (buttonCount - 1) * gap + 24f;
        float px = cx - pw * 0.5f;
        float py = (lh - ph) * 0.5f;
        panel(px, py, pw, ph);
        headingOrnament("Game Menu", cx, py + 20f);

        float bw = 340f;
        float bx = cx - bw * 0.5f;
        float by = py + 22f + headH + 18f;
        if (button(bx, by, bw, bh, "Back to Game", BTN_PRIMARY, true)) {
            setScreen(Screen.PLAYING);
        }
        by += bh + gap;
        if (button(bx, by, bw, bh, "Options", BTN_SECONDARY, true)) {
            optionsRoot = Screen.PAUSE;
            setScreen(Screen.OPTIONS);
        }
        by += bh + gap;
        if (showAdmin) {
            if (button(bx, by, bw, bh, "Admin Panel", BTN_SECONDARY, true)) {
                setScreen(Screen.ADMIN_PANEL);
            }
            by += bh + gap;
        }
        if (button(bx, by, bw, bh, "Quit to Title", BTN_SECONDARY, true)) {
            multiplayer.disconnect();
            optionsRoot = Screen.MAIN_MENU;
            setScreen(Screen.MAIN_MENU);
        }
    }

    private void drawAdminPanel() {
        dim(0.66f);
        if (adminNeedsRefresh) {
            if (multiplayer.requestAdminPlayers()) adminNeedsRefresh = false;
        }
        float cx = lw * 0.5f;
        float headH = r.lineHeight(F_HEADING);
        float bodyH = r.lineHeight(F_BODY);
        float smallH = r.lineHeight(F_SMALL);
        float pw = Math.min(900f, lw - 60f);
        float ph = Math.min(640f, lh - 50f);
        float px = cx - pw * 0.5f;
        float py = (lh - ph) * 0.5f;
        panel(px, py, pw, ph);
        headingOrnament("Admin Panel", cx, py + 18f);

        float x = px + 30f;
        float w = pw - 60f;
        float y = py + 22f + headH + 14f;
        List<MultiplayerClient.AdminPlayer> players = multiplayer.adminPlayers();

        r.text(F_BODY, "Online players (" + players.size() + ")", x, y,
                C_TEXT[0], C_TEXT[1], C_TEXT[2], C_TEXT[3]);
        if (button(x + w - 140f, y - 4f, 140f, 32f, "Refresh", BTN_SECONDARY, true)) {
            adminNeedsRefresh = true;
        }
        y += bodyH + 8f;

        int maxRows = 4;
        int shown = Math.min(maxRows, players.size());
        boolean overflow = players.size() > maxRows;
        float rowH = 26f;
        float listH = maxRows * rowH + (overflow ? 20f : 0f) + 12f;
        insetBox(x, y, w, listH);
        if (players.isEmpty()) {
            textC(F_SMALL, "No players in the list. Press Refresh.", x + w * 0.5f, y + 20f, C_MUTED);
        } else {
            for (int i = 0; i < shown; i++) {
                MultiplayerClient.AdminPlayer p = players.get(i);
                float rowY = y + 6f + i * rowH;
                boolean rowHovered = inside(x + 6f, rowY, w - 12f, rowH - 2f);
                boolean selected = p.userId.equals(adminTargetId);
                if (selected) {
                    r.roundedRectGradient(x + 6f, rowY, w - 12f, rowH - 2f, 6f,
                            0.10f, 0.32f, 0.28f, 0.95f, 0.05f, 0.18f, 0.16f, 0.95f);
                    fill(x + 7f, rowY + 4f, 2.2f, rowH - 10f, 1.1f, C_GOLD_LIGHT[0], C_GOLD_LIGHT[1], C_GOLD_LIGHT[2], 0.9f);
                } else if (rowHovered) {
                    fill(x + 6f, rowY, w - 12f, rowH - 2f, 6f, 0.15f, 0.25f, 0.28f, 0.85f);
                }
                String label = (p.email == null || p.email.isBlank() ? "(no email)" : p.email)
                        + "  ·  " + p.role + "  ·  " + shortId(p.userId) + (p.self ? "  (you)" : "");
                float[] col = selected ? C_ACCENT : C_TEXT;
                r.text(F_SMALL, fitText(F_SMALL, label, w - 40f), x + 18f, rowY + 5f,
                        col[0], col[1], col[2], col[3]);
                if (mousePressed && rowHovered) {
                    mousePressed = false;
                    adminTargetId = p.userId;
                    adminTargetLabel = (p.email == null || p.email.isBlank() ? p.userId : p.email);
                    host.uiClick();
                }
            }
            if (overflow) {
                r.text(F_SMALL, "+ " + (players.size() - shown)
                                + " more online. Use a full user id in the console.",
                        x + 16f, y + 6f + shown * rowH + 1f,
                        C_MUTED[0], C_MUTED[1], C_MUTED[2], C_MUTED[3]);
            }
        }
        y += listH + 8f;

        String targetText = adminTargetId == null
                ? "Target: none selected (click a player)"
                : "Target: " + (adminTargetLabel == null ? adminTargetId : adminTargetLabel)
                        + "  [" + shortId(adminTargetId) + "]";
        float[] targetCol = adminTargetId == null ? C_MUTED : C_ACCENT;
        diamond(x + 4f, y + smallH * 0.5f, 2.4f, adminTargetId == null ? C_GOLD_DIM : C_GOLD_LIGHT, 0.85f);
        r.text(F_SMALL, fitText(F_SMALL, targetText, w - 14f), x + 14f, y,
                targetCol[0], targetCol[1], targetCol[2], targetCol[3]);
        y += smallH + 10f;

        r.text(F_SMALL, "Command (press Enter to run, type help)", x, y,
                C_MUTED[0], C_MUTED[1], C_MUTED[2], C_MUTED[3]);
        y += smallH + 6f;
        float inputH = 36f;
        insetBox(x, y, w, inputH);
        fill(x + 10f, y + 2.4f, w - 20f, 1.1f, C_GOLD_LIGHT[0], C_GOLD_LIGHT[1], C_GOLD_LIGHT[2], 0.30f);
        r.text(F_BODY, fitText(F_BODY, adminInput + "_", w - 24f), x + 12f,
                y + (inputH - bodyH) * 0.5f - 1f, C_TEXT[0], C_TEXT[1], C_TEXT[2], C_TEXT[3]);
        if (mousePressed && inside(x, y, w, inputH)) mousePressed = false;
        y += inputH + 12f;

        float by = py + ph - 24f - 40f;
        float logH = Math.max(70f, by - 14f - y);
        insetBox(x, y, w, logH);
        float ly = y + 8f;
        for (String line : adminLog) {
            float[] col = line.startsWith("Error:") ? C_OFFLINE
                    : (line.startsWith(">") ? C_MUTED : C_SUBTITLE);
            r.text(F_SMALL, fitText(F_SMALL, line, w - 24f), x + 12f, ly,
                    col[0], col[1], col[2], col[3]);
            ly += smallH + 3f;
        }

        if (button(x, by, 190f, 40f, "Run Command", BTN_PRIMARY, true)) submitAdminCommand();
        if (button(x + w - 170f, by, 170f, 40f, "Back", BTN_SECONDARY, true)) goBack();
    }

    private static String shortId(String id) {
        if (id == null) return "?";
        return id.length() <= 8 ? id : id.substring(0, 8);
    }

    private String resolveAdminTarget(String token) {
        if (token == null || token.isBlank()) return null;
        if ("@".equals(token) || "@selected".equalsIgnoreCase(token)) return adminTargetId;
        String t = token.trim();
        if (t.matches("(?i)[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")) return t;
        String q = t.toLowerCase(Locale.ROOT);
        String match = null;
        int matches = 0;
        for (MultiplayerClient.AdminPlayer p : multiplayer.adminPlayers()) {
            String em = p.email == null ? "" : p.email.toLowerCase(Locale.ROOT);
            String id = p.userId.toLowerCase(Locale.ROOT);
            if (em.equals(q) || em.startsWith(q) || id.startsWith(q)) {
                match = p.userId;
                matches++;
            }
        }
        return matches == 1 ? match : null;
    }

    private void submitAdminCommand() {
        String raw = adminInput.trim();
        adminInput = "";
        if (raw.isEmpty()) return;
        pushAdminLog("> " + raw);
        String[] parts = raw.split("\\s+");
        String cmd = parts[0].toLowerCase(Locale.ROOT);
        if (cmd.equals("help") || cmd.equals("?")) {
            pushAdminLog("Commands: players, clear, ban <player> [seconds], unban <player>, mute <player> [seconds], unmute <player>");
            pushAdminLog("role <player> <player|gamemaster|admin>, credits <player> <amount>");
            pushAdminLog("inventory <player> <item> <count>, stat <player> <name> <value>");
            pushAdminLog("currency <player> <name> <value>, cosmetic <player> <id>");
            pushAdminLog("Use @ as the selected target, or a full user id, email or id prefix.");
            return;
        }
        if (cmd.equals("players") || cmd.equals("refresh")) {
            adminNeedsRefresh = true;
            return;
        }
        if (cmd.equals("clear")) {
            adminLog.clear();
            return;
        }
        boolean sent = false;
        switch (cmd) {
            case "ban" -> {
                if (parts.length < 2) { pushAdminLog("Error: Use ban <player> [seconds]."); return; }
                String target = resolveAdminTarget(parts[1]);
                if (target == null) { pushAdminLog(adminTargetError()); return; }
                Long len = parts.length >= 3 ? parseLongArg(parts[2]) : 0L;
                if (len == null || len < 0) { pushAdminLog("Error: Seconds must be 0 or more. 0 is permanent."); return; }
                sent = multiplayer.adminBan(target, len);
            }
            case "unban" -> {
                if (parts.length < 2) { pushAdminLog("Error: Use unban <player>."); return; }
                String target = resolveAdminTarget(parts[1]);
                if (target == null) { pushAdminLog(adminTargetError()); return; }
                sent = multiplayer.adminUnban(target);
            }
            case "mute" -> {
                if (parts.length < 2) { pushAdminLog("Error: Use mute <player> [seconds]."); return; }
                String target = resolveAdminTarget(parts[1]);
                if (target == null) { pushAdminLog(adminTargetError()); return; }
                Long len = parts.length >= 3 ? parseLongArg(parts[2]) : 0L;
                if (len == null || len < 0) { pushAdminLog("Error: Seconds must be 0 or more. 0 is permanent."); return; }
                sent = multiplayer.adminMute(target, len);
            }
            case "unmute" -> {
                if (parts.length < 2) { pushAdminLog("Error: Use unmute <player>."); return; }
                String target = resolveAdminTarget(parts[1]);
                if (target == null) { pushAdminLog(adminTargetError()); return; }
                sent = multiplayer.adminUnmute(target);
            }
            case "role", "setrole" -> {
                if (parts.length < 3) { pushAdminLog("Error: Use role <player> <player|gamemaster|admin>."); return; }
                String target = resolveAdminTarget(parts[1]);
                if (target == null) { pushAdminLog(adminTargetError()); return; }
                String newRole = parts[2].toLowerCase(Locale.ROOT);
                if (!newRole.equals("player") && !newRole.equals("gamemaster") && !newRole.equals("admin")) {
                    pushAdminLog("Error: Role must be player, gamemaster or admin.");
                    return;
                }
                sent = multiplayer.adminSetRole(target, newRole);
            }
            case "credits" -> {
                if (parts.length < 3) { pushAdminLog("Error: Use credits <player> <amount>."); return; }
                String target = resolveAdminTarget(parts[1]);
                if (target == null) { pushAdminLog(adminTargetError()); return; }
                Long amount = parseLongArg(parts[2]);
                if (amount == null) { pushAdminLog("Error: Amount must be a whole number."); return; }
                sent = multiplayer.adminCredits(target, amount);
            }
            case "inventory" -> {
                if (parts.length < 4) { pushAdminLog("Error: Use inventory <player> <item> <count>."); return; }
                String target = resolveAdminTarget(parts[1]);
                if (target == null) { pushAdminLog(adminTargetError()); return; }
                Long count = parseLongArg(parts[3]);
                if (count == null) { pushAdminLog("Error: Count must be a whole number."); return; }
                sent = multiplayer.adminInventorySet(target, parts[2], count);
            }
            case "stat" -> {
                if (parts.length < 4) { pushAdminLog("Error: Use stat <player> <name> <value>."); return; }
                String target = resolveAdminTarget(parts[1]);
                if (target == null) { pushAdminLog(adminTargetError()); return; }
                Long value = parseLongArg(parts[3]);
                if (value == null) { pushAdminLog("Error: Value must be a whole number."); return; }
                sent = multiplayer.adminStatSet(target, parts[2], value);
            }
            case "currency" -> {
                if (parts.length < 4) { pushAdminLog("Error: Use currency <player> <name> <value>."); return; }
                String target = resolveAdminTarget(parts[1]);
                if (target == null) { pushAdminLog(adminTargetError()); return; }
                Long value = parseLongArg(parts[3]);
                if (value == null) { pushAdminLog("Error: Value must be a whole number."); return; }
                sent = multiplayer.adminCurrencySet(target, parts[2], value);
            }
            case "cosmetic" -> {
                if (parts.length < 3) { pushAdminLog("Error: Use cosmetic <player> <id>."); return; }
                String target = resolveAdminTarget(parts[1]);
                if (target == null) { pushAdminLog(adminTargetError()); return; }
                sent = multiplayer.adminCosmeticUnlock(target, parts[2]);
            }
            default -> {
                pushAdminLog("Error: Unknown command. Type help.");
                return;
            }
        }
        if (!sent) pushAdminLog("Error: Not connected to the server.");
    }

    private static Long parseLongArg(String s) {
        try {
            return Long.parseLong(s);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String adminTargetError() {
        return "Error: Select an online player, or use a full user id or email.";
    }

    private void drawOptions() {
        dim(0.72f);
        float cx = lw * 0.5f;
        float headH = r.lineHeight(F_HEADING);
        float pw = 500f;
        float bh = 42f;
        float gap = 10f;
        int count = 5;
        float ph = 22f + headH + 18f + count * bh + (count - 1) * gap + 24f;
        float px = cx - pw * 0.5f;
        float py = (lh - ph) * 0.5f;
        panel(px, py, pw, ph);
        headingOrnament("Options", cx, py + 20f);

        float bw = 340f;
        float bx = cx - bw * 0.5f;
        float by = py + 22f + headH + 18f;
        if (button(bx, by, bw, bh, "Sound...", BTN_SECONDARY, true)) setScreen(Screen.SOUNDS);
        by += bh + gap;
        if (button(bx, by, bw, bh, "Settings...", BTN_SECONDARY, true)) setScreen(Screen.SETTINGS);
        by += bh + gap;
        if (button(bx, by, bw, bh, "Controls...", BTN_SECONDARY, true)) setScreen(Screen.CONTROLS);
        by += bh + gap;
        if (button(bx, by, bw, bh, "Server List...", BTN_SECONDARY, true)) {
            serversRoot = Screen.OPTIONS;
            setScreen(Screen.SERVERS);
        }
        by += bh + gap;
        if (button(bx, by, bw, bh, "Back", BTN_SECONDARY, true)) goBack();
    }

    private void drawSounds() {
        dim(0.76f);
        float cx = lw * 0.5f;
        float headH = r.lineHeight(F_HEADING);
        float pw = Math.min(720f, lw - 70f);
        float rowH = 46f;
        float bh = 42f;
        float ph = 22f + headH + 18f + 6f * rowH + 16f + bh + 24f;
        float px = cx - pw * 0.5f;
        float py = (lh - ph) * 0.5f;
        panel(px, py, pw, ph);
        headingOrnament("Sound Options", cx, py + 20f);

        float sx = px + 34f;
        float sw = pw - 68f;
        float labelW = 214f;
        float y = py + 22f + headH + 18f;
        settings.volMaster = sliderRow(SL_MASTER, sx, y, sw, labelW, rowH, "Master Volume", settings.volMaster, 0, 100, settings.volMaster + "%");
        y += rowH;
        settings.volMusic = sliderRow(SL_MUSIC, sx, y, sw, labelW, rowH, "Music", settings.volMusic, 0, 100, settings.volMusic + "%");
        y += rowH;
        settings.volBlocks = sliderRow(SL_BLOCKS, sx, y, sw, labelW, rowH, "Blocks", settings.volBlocks, 0, 100, settings.volBlocks + "%");
        y += rowH;
        settings.volEffects = sliderRow(SL_EFFECTS, sx, y, sw, labelW, rowH, "Effects (steps, landing)", settings.volEffects, 0, 100, settings.volEffects + "%");
        y += rowH;
        settings.volAmbient = sliderRow(SL_AMBIENT, sx, y, sw, labelW, rowH, "Ambient", settings.volAmbient, 0, 100, settings.volAmbient + "%");
        y += rowH;
        settings.volUi = sliderRow(SL_UI, sx, y, sw, labelW, rowH, "User Interface", settings.volUi, 0, 100, settings.volUi + "%");

        float by = py + ph - 24f - bh;
        if (button(cx - 100f, by, 200f, bh, "Back", BTN_SECONDARY, true)) goBack();
    }

    private void drawSettings() {
        dim(0.76f);
        float cx = lw * 0.5f;
        float headH = r.lineHeight(F_HEADING);
        float pw = Math.min(660f, lw - 70f);
        float slH = 46f;
        float tgH = 42f;
        float bh = 42f;
        float ph = 22f + headH + 18f + 3f * slH + tgH * 2f + 14f + bh + 24f;
        float px = cx - pw * 0.5f;
        float py = (lh - ph) * 0.5f;
        panel(px, py, pw, ph);
        headingOrnament("Settings", cx, py + 20f);

        float sx = px + 34f;
        float sw = pw - 68f;
        float labelW = 190f;
        float y = py + 22f + headH + 18f;
        settings.fov = sliderRow(SL_FOV, sx, y, sw, labelW, slH, "Field of View", settings.fov, 50, 110, settings.fov + "\u00B0");
        y += slH;
        settings.renderDistance = sliderRow(SL_DISTANCE, sx, y, sw, labelW, slH, "Render Distance", settings.renderDistance, 2, 8, settings.renderDistance + " chunks");
        y += slH;
        settings.brightness = sliderRow(SL_BRIGHTNESS, sx, y, sw, labelW, slH, "Brightness", settings.brightness, 50, 150, settings.brightness + "%");
        y += slH;
        if (toggle(sx, y, sw, tgH, "Fullscreen", settings.fullscreen)) {
            settings.fullscreen = !settings.fullscreen;
            host.videoChanged();
            settings.save();
        }
        y += tgH;
        if (toggle(sx, y, sw, tgH, "VSync", settings.vsync)) {
            settings.vsync = !settings.vsync;
            host.videoChanged();
            settings.save();
        }

        float by = py + ph - 24f - bh;
        if (button(cx - 100f, by, 200f, bh, "Back", BTN_SECONDARY, true)) goBack();
    }

    private void drawControls() {
        dim(0.76f);
        float cx = lw * 0.5f;
        float headH = r.lineHeight(F_HEADING);
        float smallH = r.lineHeight(F_SMALL);
        float pw = Math.min(680f, lw - 70f);
        float rowH = 33f;
        float bh = 42f;
        float ph = 20f + headH + 16f + smallH + 12f + GameSettings.ACTION_COUNT * rowH + 14f + bh + 22f;
        float px = cx - pw * 0.5f;
        float py = (lh - ph) * 0.5f;
        panel(px, py, pw, ph);
        headingOrnament("Controls", cx, py + 18f);
        String hint = rebinding
                ? "Press a key or mouse button...  (Esc cancels)"
                : "Click a binding, then press a key or mouse button. Esc cancels.";
        textC(F_SMALL, hint, cx, py + 18f + headH + 8f, rebinding ? C_ACCENT : C_MUTED);

        float rowX = px + 34f;
        float rowW = pw - 68f;
        float y = py + 20f + headH + 16f + smallH + 12f;
        for (int i = 0; i < GameSettings.ACTION_COUNT; i++) {
            drawKeybindRow(i, rowX, y, rowW, rowH - 4f);
            y += rowH;
        }

        float by = py + ph - 22f - bh;
        float bw = 200f;
        if (button(rowX, by, bw, bh, "Reset Defaults", BTN_SECONDARY, true)) {
            settings.resetKeyDefaults();
            settings.save();
            cancelRebind();
        }
        if (button(rowX + rowW - bw, by, bw, bh, "Back", BTN_SECONDARY, true)) goBack();
    }

    private void drawKeybindRow(int action, float x, float y, float w, float h) {
        float bw = 166f;
        float bh = 28f;
        float bx = x + w - bw;
        float by = y + (h - bh) * 0.5f;
        boolean awaiting = rebinding && rebindAction == action;
        boolean hovered = !rebinding && inside(bx, by, bw, bh);

        if (hovered || awaiting) {
            fill(x - 8f, y + 0.5f, w + 16f, h - 1f, 8f, 1f, 1f, 1f, awaiting ? 0.075f : 0.04f);
        }
        float fh = r.lineHeight(F_BODY);
        diamond(x + 4f, y + h * 0.5f, 2.3f, awaiting ? C_ACCENT : C_GOLD_DIM, awaiting ? 1f : 0.75f);
        r.text(F_BODY, GameSettings.ACTION_NAMES[action], x + 14f, y + (h - fh) * 0.5f - 0.5f,
                C_TEXT[0], C_TEXT[1], C_TEXT[2], C_TEXT[3]);

        fill(bx - 1.3f, by - 1.3f, bw + 2.6f, bh + 2.6f, 8f, 0.02f, 0.04f, 0.05f, 0.70f);
        float[] border = awaiting ? C_ACCENT : (hovered ? C_GOLD_LIGHT : C_MENU_BTN_BORDER);
        fill(bx, by, bw, bh, 7f, border[0], border[1], border[2], border[3]);
        if (awaiting) {
            r.roundedRectGradient(bx + 1.4f, by + 1.4f, bw - 2.8f, bh - 2.8f, 5.6f,
                    0.10f, 0.30f, 0.27f, 0.98f, 0.05f, 0.17f, 0.15f, 0.98f);
            r.roundedRect(bx + 6f, by + 3.2f, bw - 12f, 6f, 3f, 1f, 1f, 1f, 0.14f);
        } else if (hovered) {
            r.roundedRectGradient(bx + 1.4f, by + 1.4f, bw - 2.8f, bh - 2.8f, 5.6f,
                    C_MENU_BTN_TOP[0], C_MENU_BTN_TOP[1], C_MENU_BTN_TOP[2], 0.97f,
                    C_MENU_BTN_BOTTOM[0], C_MENU_BTN_BOTTOM[1], C_MENU_BTN_BOTTOM[2], 0.98f);
            r.roundedRect(bx + 6f, by + 3.2f, bw - 12f, 6f, 3f, 1f, 1f, 1f, 0.09f);
        } else {
            r.roundedRectGradient(bx + 1.4f, by + 1.4f, bw - 2.8f, bh - 2.8f, 5.6f,
                    0.08f, 0.17f, 0.20f, 0.94f, 0.04f, 0.09f, 0.11f, 0.96f);
        }
        diamond(bx + 11f, by + bh * 0.5f, 2.2f, awaiting ? C_ACCENT : C_GOLD_DIM, 0.75f);
        diamond(bx + bw - 11f, by + bh * 0.5f, 2.2f, awaiting ? C_ACCENT : C_GOLD_DIM, 0.75f);
        String label = awaiting ? "Press a key..." : GameSettings.keyName(settings.keys[action]);
        float sh = r.lineHeight(F_SMALL);
        float tw = r.textWidth(F_SMALL, label);
        float[] tc = awaiting ? C_ACCENT : (hovered ? C_WHITE_TEXT : C_CREAM);
        r.text(F_SMALL, label, bx + (bw - tw) * 0.5f + 1f, by + (bh - sh) * 0.5f - 0.5f + 1f,
                0f, 0f, 0f, 0.45f);
        r.text(F_SMALL, label, bx + (bw - tw) * 0.5f, by + (bh - sh) * 0.5f - 0.5f,
                tc[0], tc[1], tc[2], tc[3]);

        if (hovered && mousePressed) {
            mousePressed = false;
            startRebind(action);
        }
    }

    private void drawServerIcon(float x, float y, float[] color) {
        // Three ascending signal bars.
        float baseY = y + 11f;
        for (int i = 0; i < 3; i++) {
            float h = 4f + i * 3f;
            r.quad(x + i * 4f, baseY - h, 2.5f, h, color[0], color[1], color[2], color[3]);
        }
    }

    private String fitText(int font, String s, float maxW) {
        if (r.textWidth(font, s) <= maxW) return s;
        String cut = s;
        while (cut.length() > 1 && r.textWidth(font, cut + "...") > maxW) {
            cut = cut.substring(0, cut.length() - 1);
        }
        return cut.trim() + "...";
    }

    /** Opens a real connection and login handshake on a background thread. */
    private void startJoin(String host, int port, String label, boolean localDev) {
        if (joinInProgress) return;
        joinInProgress = true;
        joinFinished = false;
        joinError = null;
        final int gen = ++joinGeneration;
        serverMessage = "Connecting to " + label + "...";
        Thread t = new Thread(() -> {
            String token = devAccess.awaitAccessToken(12000);
            if (gen != joinGeneration) return;
            if (token == null || token.isBlank()) {
                finishJoin(gen, false, "Sign in with the launcher to join servers.");
                return;
            }
            boolean ok = multiplayer.connectBlocking(host, port, token, label);
            if (gen != joinGeneration) return;
            String error = multiplayer.errorMessage();
            if (!ok && localDev && (error == null || error.startsWith("Could not connect"))) {
                error = "Local dev server is not running on 127.0.0.1:25566.";
            }
            finishJoin(gen, ok, error);
        }, "NebulaJoin");
        t.setDaemon(true);
        t.start();
    }

    private void finishJoin(int gen, boolean ok, String error) {
        if (gen != joinGeneration) return;
        joinSuccess = ok;
        joinError = error;
        joinFinished = true;
    }

    private void cancelJoin() {
        joinGeneration++;
        joinInProgress = false;
        joinFinished = false;
        multiplayer.disconnect();
    }

    private void drawServers() {
        dim(0.80f);
        String notice = serverList.consumeNotice();
        if (notice != null) serverMessage = notice;

        float cx = lw * 0.5f;
        float headH = r.lineHeight(F_HEADING);
        float smallH = r.lineHeight(F_SMALL);
        List<ServerList.Entry> list = serverList.entries();
        if (selectedRealm >= list.size()) selectedRealm = Math.max(0, list.size() - 1);
        if (selectedRealm < 0) selectedRealm = 0;
        int pages = Math.max(1, (list.size() + SERVERS_PER_PAGE - 1) / SERVERS_PER_PAGE);
        int page = Math.min(pages - 1, Math.max(0, selectedRealm / SERVERS_PER_PAGE));
        boolean pager = pages > 1;
        float pagerH = pager ? 34f : 0f;

        float pw = Math.min(1040f, lw - 70f);
        float gap = 14f;
        float bh = 42f;
        float cardH = 88f;
        float ph = 22f + headH + 20f + pagerH + cardH + 16f + smallH + 12f + bh + 24f;
        float px = cx - pw * 0.5f;
        float py = (lh - ph) * 0.5f;
        panel(px, py, pw, ph);
        headingOrnament("Server List  ·  Multiplayer Realms", cx, py + 20f);

        float contentX = px + 26f;
        float contentW = pw - 52f;
        float cardW = (contentW - gap * 2f) / 3f;
        float cardY = py + 22f + headH + 20f;
        if (pager) {
            float bw = 84f;
            float bh2 = 26f;
            float by2 = cardY + 2f;
            if (button(cx - 170f, by2, bw, bh2, "Prev", BTN_SECONDARY, page > 0)) {
                selectedRealm = Math.max(0, (page - 1) * SERVERS_PER_PAGE);
                serverMessage = null;
            }
            if (button(cx + 170f - bw, by2, bw, bh2, "Next", BTN_SECONDARY, page < pages - 1)) {
                selectedRealm = Math.min(list.size() - 1, (page + 1) * SERVERS_PER_PAGE);
                serverMessage = null;
            }
            textC(F_SMALL, "Page " + (page + 1) + " / " + pages, cx, by2 + (bh2 - smallH) * 0.5f, C_MUTED);
            cardY += pagerH;
        }

        if (list.isEmpty()) {
            fill(contentX + 2f, cardY + 5f, contentW, cardH, 12f, 0f, 0f, 0f, 0.26f);
            fill(contentX, cardY, contentW, cardH, 11f, C_GOLD[0], C_GOLD[1], C_GOLD[2], 0.55f);
            r.roundedRectGradient(contentX + 1.6f, cardY + 1.6f, contentW - 3.2f, cardH - 3.2f, 9.4f,
                    0.07f, 0.16f, 0.19f, 0.95f, 0.03f, 0.08f, 0.10f, 0.96f);
            r.roundedRect(contentX + 8f, cardY + 4f, contentW - 16f, 18f, 4f, 1f, 1f, 1f, 0.04f);
            String text;
            if (serverList.isRefreshing()) {
                text = "Loading servers...";
            } else if (serverList.loadError() != null) {
                text = serverList.loadError();
            } else {
                text = "No servers are listed right now. Press Refresh to check again.";
            }
            float eh = r.lineHeight(F_BODY);
            textC(F_BODY, text, cx, cardY + (cardH - eh) * 0.5f, C_MUTED);
        } else {
            int from = page * SERVERS_PER_PAGE;
            int count = Math.min(SERVERS_PER_PAGE, list.size() - from);
            for (int slot = 0; slot < count; slot++) {
                int index = from + slot;
                ServerList.Entry entry = list.get(index);
                ServerList.ServerInfo info = entry.info;
                float x = contentX + slot * (cardW + gap);
                boolean selected = selectedRealm == index;
                boolean hovered = inside(x, cardY, cardW, cardH);
                fill(x + 2f, cardY + 5f, cardW, cardH, 12f, 0f, 0f, 0f, selected ? 0.36f : 0.26f);
                if (selected) {
                    fill(x - 3f, cardY - 3f, cardW + 6f, cardH + 6f, 14f, 0.25f, 0.85f, 0.68f, 0.10f);
                }
                float[] border = selected ? C_CARD_SELECTED_BORDER : (hovered ? C_GOLD_LIGHT : C_MENU_BTN_BORDER);
                fill(x - 1.3f, cardY - 1.3f, cardW + 2.6f, cardH + 2.6f, 12f, 0.02f, 0.04f, 0.05f, 0.70f);
                fill(x, cardY, cardW, cardH, 11f, border[0], border[1], border[2], border[3]);
                if (selected) {
                    r.roundedRectGradient(x + 1.6f, cardY + 1.6f, cardW - 3.2f, cardH - 3.2f, 9.4f,
                            0.08f, 0.27f, 0.24f, 0.98f, 0.04f, 0.13f, 0.12f, 0.98f);
                } else if (hovered) {
                    r.roundedRectGradient(x + 1.6f, cardY + 1.6f, cardW - 3.2f, cardH - 3.2f, 9.4f,
                            0.12f, 0.26f, 0.29f, 0.97f, 0.05f, 0.13f, 0.15f, 0.98f);
                } else {
                    r.roundedRectGradient(x + 1.6f, cardY + 1.6f, cardW - 3.2f, cardH - 3.2f, 9.4f,
                            0.07f, 0.16f, 0.19f, 0.94f, 0.03f, 0.08f, 0.10f, 0.96f);
                }
                r.roundedRect(x + 7f, cardY + 4f, cardW - 14f, 18f, 4f, 1f, 1f, 1f, selected ? 0.08f : 0.045f);
                if (selected) {
                    fill(x + 14f, cardY + cardH - 10f, cardW - 28f, 1.2f, 0.95f, 0.85f, 0.62f, 0.32f);
                    diamond(x + 14f, cardY + cardH - 10f, 2.6f, C_GOLD_LIGHT, 0.9f);
                    diamond(x + cardW - 14f, cardY + cardH - 10f, 2.6f, C_GOLD_LIGHT, 0.9f);
                } else {
                    diamond(x + cardW - 12f, cardY + cardH - 12f, 2f, C_GOLD_DIM, hovered ? 0.8f : 0.55f);
                }

                float bodyH = r.lineHeight(F_BODY);
                String name = fitText(F_BODY, info.name, cardW - 112f);
                r.text(F_BODY, name, x + 14f, cardY + 12f, C_TEXT[0], C_TEXT[1], C_TEXT[2], C_TEXT[3]);

                Boolean online = entry.online;
                String status;
                float[] statusColor;
                if (online == null) {
                    status = "Checking...";
                    statusColor = C_MUTED;
                } else if (online) {
                    status = "Online";
                    statusColor = C_ONLINE;
                } else {
                    status = "Offline";
                    statusColor = C_OFFLINE;
                }
                float ow = r.textWidth(F_SMALL, status);
                float ox = x + cardW - 14f - ow;
                r.text(F_SMALL, status, ox, cardY + 15f, statusColor[0], statusColor[1], statusColor[2], statusColor[3]);
                drawServerIcon(ox - 16f, cardY + 14f, statusColor);

                String detail;
                if (online == null) {
                    detail = info.players + "/" + info.maxPlayers + "  ·  ...";
                } else if (online) {
                    detail = info.players + "/" + info.maxPlayers + "  ·  " + entry.pingMs + " ms";
                } else {
                    detail = info.players + "/" + info.maxPlayers + "  ·  -- ms";
                }
                r.text(F_SMALL, detail, x + 14f, cardY + 12f + bodyH + 8f,
                        C_MUTED[0], C_MUTED[1], C_MUTED[2], C_MUTED[3]);

                if (mousePressed && hovered && !joinInProgress) {
                    mousePressed = false;
                    if (selectedRealm != index) {
                        selectedRealm = index;
                        serverMessage = null;
                    }
                    host.uiClick();
                }
            }
        }

        // Status message line.
        float msgY = cardY + cardH + 16f;
        String line;
        float[] lineColor = C_MUTED;
        if (joinInProgress) {
            line = serverMessage == null ? "Connecting..." : serverMessage;
            lineColor = C_ACCENT;
        } else if (serverList.isRefreshing()) {
            line = "Updating server list...";
            lineColor = C_ACCENT;
        } else if (serverMessage != null) {
            line = serverMessage;
            lineColor = C_ACCENT;
        } else if (list.isEmpty()) {
            line = "Press Refresh to load servers.";
        } else {
            line = "Select a realm, then press Join Server.";
        }
        textC(F_SMALL, fitText(F_SMALL, line, contentW), cx, msgY, lineColor);

        float by = py + ph - 24f - bh;
        boolean showDev = devAccess.isAdmin();
        int btnCount = showDev ? 4 : 3;
        float bgap = showDev ? 10f : 12f;
        float btnW = (contentW - bgap * (btnCount - 1)) / btnCount;
        float bx = contentX;
        ServerList.Entry chosen = list.isEmpty() ? null
                : list.get(Math.max(0, Math.min(selectedRealm, list.size() - 1)));
        if (button(bx, by, btnW, bh, "Join Server", BTN_SECONDARY, chosen != null && !joinInProgress)) {
            if (chosen.online == null) {
                serverMessage = "Still checking " + chosen.info.name + "...";
            } else if (Boolean.FALSE.equals(chosen.online)) {
                serverMessage = chosen.info.name + " is offline. Choose another server.";
            } else if (chosen.versionIssue != null) {
                serverMessage = chosen.versionIssue;
            } else {
                startJoin(chosen.info.host, chosen.info.port, chosen.info.name, false);
            }
        }
        bx += btnW + bgap;
        if (showDev) {
            if (button(bx, by, btnW, bh, "Join Local Dev Server", BTN_SECONDARY, !joinInProgress)) {
                startJoin("127.0.0.1", 25566, "Local Dev Server", true);
            }
            bx += btnW + bgap;
        }
        if (button(bx, by, btnW, bh, "Refresh", BTN_SECONDARY, !joinInProgress)) {
            serverList.refresh(true);
            serverMessage = null;
        }
        bx += btnW + bgap;
        if (button(bx, by, btnW, bh, "Back", BTN_SECONDARY, true)) {
            backFromServers();
        }
    }

    // ---------------------------------------------------------------- F3 overlay

    public void drawDebug(PerformanceMonitor stats, Player player) {
        List<String> lines = new java.util.ArrayList<>();
        lines.add("NebulaRPG " + version);
        if (multiplayer.isConnected()) {
            lines.add("Server: " + multiplayer.serverLabel() + "  (connected)");
        }
        lines.add(String.format(Locale.ROOT, "FPS: %.0f  (%.2f ms per frame)", stats.getFps(), stats.getFrameMs()));
        lines.add(String.format(Locale.ROOT, "XYZ: %.2f / %.2f / %.2f   Facing: %s (yaw %.1f, pitch %.1f)",
                player.pos.x, player.pos.y, player.pos.z, facing(player), player.yaw, player.pitch));
        lines.add(cpuLine(stats));
        lines.add(gpuLine(stats));
        lines.add(ramLine(stats));
        float lineStep = r.lineHeight(F_SMALL) + 4f;
        float y = 10f;
        for (String line : lines) {
            float w = r.textWidth(F_SMALL, line);
            r.quad(6f, y - 2f, w + 12f, r.lineHeight(F_SMALL) + 4f, 0, 0, 0, 0.5f);
            r.text(F_SMALL, line, 12f, y, 1f, 1f, 1f, 1f);
            y += lineStep;
        }
    }

    private static String facing(Player player) {
        Vector3f d = player.lookDir();
        if (Math.abs(d.x) > Math.abs(d.z)) return d.x > 0 ? "east" : "west";
        return d.z < 0 ? "north" : "south";
    }

    private static String cpuLine(PerformanceMonitor stats) {
        String name = stats.getCpuName();
        if (name == null) name = "Unknown CPU";
        double load = stats.getCpuLoadPercent();
        String loadText = load < 0 ? "N/A" : String.format(Locale.ROOT, "%.1f%%", load);
        return "CPU: " + name + "  -  load " + loadText;
    }

    private static String gpuLine(PerformanceMonitor stats) {
        String name = stats.getGpuName();
        double load = stats.getGpuLoadPercent();
        if (name == null && load < 0) return "GPU: N/A";
        String loadText = load < 0 ? "N/A" : String.format(Locale.ROOT, "%.1f%%", load);
        return "GPU: " + (name == null ? "Unknown GPU" : name) + "  -  usage " + loadText;
    }

    private static String ramLine(PerformanceMonitor stats) {
        long total = stats.getRamTotal();
        long used = stats.getRamUsed();
        if (total <= 0 || used < 0) return "RAM: N/A";
        double gb = 1024.0 * 1024.0 * 1024.0;
        double pct = used * 100.0 / total;
        long jvmMb = Math.max(0, stats.getJvmUsed() / (1024L * 1024L));
        return String.format(Locale.ROOT, "RAM: %.1f / %.1f GB used (%.1f%%)   JVM heap: %d MB",
                used / gb, total / gb, pct, jvmMb);
    }
}
