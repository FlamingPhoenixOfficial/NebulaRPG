package self.twilight.game;

import org.joml.Vector3f;

import java.util.List;
import java.util.Locale;

import static org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE;

/**
 * In-game menu system: main menu, pause menu, options, sound, settings, controls,
 * server list and the F3 debug overlay. Drawn in logical pixels, where a
 * 720-pixel-high framebuffer is always 720 logical pixels tall.
 */
public class GameUi {
    public enum Screen { PLAYING, MAIN_MENU, PAUSE, OPTIONS, SOUNDS, SETTINGS, CONTROLS, SERVERS }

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
    private static final int SERVERS_PER_PAGE = 3;

    private final GameSettings settings;
    private final String version;
    private final Host host;
    private final UiRenderer r;
    private final ServerList serverList;

    private Screen screen = Screen.MAIN_MENU;
    private Screen optionsRoot = Screen.MAIN_MENU;
    private Screen serversRoot = Screen.MAIN_MENU;
    private boolean rebinding;
    private int rebindAction = -1;
    private int activeSlider = -1;
    private int selectedRealm = 0;
    private String serverMessage = null;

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

    public void setScreen(Screen s) {
        if (s == screen) return;
        screen = s;
        if (s != Screen.CONTROLS) cancelRebind();
        if (s != Screen.SOUNDS && s != Screen.SETTINGS) activeSlider = -1;
        if (s == Screen.SERVERS) {
            serverMessage = null;
            serverList.ensureFresh();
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
        if (key == GLFW_KEY_ESCAPE) {
            switch (screen) {
                case PLAYING -> setScreen(Screen.PAUSE);
                case PAUSE -> setScreen(Screen.PLAYING);
                case OPTIONS, SOUNDS, SETTINGS, CONTROLS, SERVERS -> goBack();
                case MAIN_MENU -> {
                    // No action on the title screen.
                }
            }
            return true;
        }
        return false;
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
            case SERVERS -> backFromServers();
            case SOUNDS, SETTINGS, CONTROLS -> setScreen(Screen.OPTIONS);
            default -> {
            }
        }
    }

    private void backFromServers() {
        if (serversRoot == Screen.OPTIONS) setScreen(Screen.OPTIONS);
        else setScreen(Screen.MAIN_MENU);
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
        switch (screen) {
            case MAIN_MENU -> drawMainMenu(stats);
            case PAUSE -> drawPause();
            case OPTIONS -> drawOptions();
            case SOUNDS -> drawSounds();
            case SETTINGS -> drawSettings();
            case CONTROLS -> drawControls();
            case SERVERS -> drawServers();
            case PLAYING -> {
            }
        }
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

    /** Dark glass panel with antique gold border. */
    private void panel(float x, float y, float w, float h) {
        fill(x, y, w, h, 11f, C_GOLD_LINE);
        fill(x + 1.5f, y + 1.5f, w - 3f, h - 3f, 9.5f, C_PANEL);
        // Soft inner frame line.
        fill(x + 6f, y + 6f, w - 12f, 1f, C_PANEL_INNER);
        fill(x + 6f, y + h - 7f, w - 12f, 1f, C_PANEL_INNER);
    }

    /** Ornamental title: diamond, title text, diamond, with thin gold lines outward. */
    private void headingOrnament(String s, float cx, float y) {
        float w = r.textWidth(F_HEADING, s);
        float x = cx - w * 0.5f;
        float lhText = r.lineHeight(F_HEADING);
        float mid = y + lhText * 0.5f;
        r.text(F_HEADING, s, x, y, C_CREAM[0], C_CREAM[1], C_CREAM[2], C_CREAM[3]);
        float gap = 14f;
        float lineLen = 46f;
        // Diamonds next to the title.
        diamond(x - gap, mid, 4.5f, C_GOLD);
        diamond(x + w + gap, mid, 4.5f, C_GOLD);
        // Lines outward.
        float yLine = mid - 0.75f;
        fill(x - gap - 8f - lineLen, yLine, lineLen, 1.5f, C_GOLD_LINE);
        fill(x + w + gap + 8f, yLine, lineLen, 1.5f, C_GOLD_LINE);
        // Tiny end diamonds.
        diamond(x - gap - 8f - lineLen, mid, 2.5f, C_GOLD_DIM, 0.9f);
        diamond(x + w + gap + 8f + lineLen, mid, 2.5f, C_GOLD_DIM, 0.9f);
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
        float[] bg;
        float[] border;
        float[] fg;
        if (!enabled) {
            bg = C_DISABLED_BG;
            border = C_DISABLED_BORDER;
            fg = C_DISABLED_TEXT;
        } else if (style == BTN_PRIMARY) {
            bg = hovered ? C_GREEN_HOVER : C_GREEN;
            border = hovered ? C_GOLD_LIGHT : C_GOLD;
            fg = C_WHITE_TEXT;
        } else {
            bg = hovered ? C_BTN_HOVER : C_BTN;
            border = hovered ? C_GOLD : C_BTN_BORDER;
            fg = C_TEXT;
        }
        fill(x, y, w, h, 8f, border);
        fill(x + 1.5f, y + 1.5f, w - 3f, h - 3f, 6.5f, bg);
        if (enabled && style == BTN_PRIMARY) {
            // Soft highlight along the top and small gold end marks.
            fill(x + 6f, y + 3.5f, w - 12f, Math.max(3f, h * 0.16f), 2.5f, 1f, 1f, 1f, 0.08f);
            diamond(x + 14f, y + h * 0.5f, 3.5f, C_GOLD_LIGHT);
            diamond(x + w - 14f, y + h * 0.5f, 3.5f, C_GOLD_LIGHT);
        }
        float fh = r.lineHeight(F_BODY);
        textC(F_BODY, label, x + w * 0.5f, y + (h - fh) * 0.5f - 1f, fg);
        if (hovered && mousePressed) {
            mousePressed = false;
            host.uiClick();
            return true;
        }
        return false;
    }

    /** Inline slider: label on the left, track in the middle, value on the right. */
    private int sliderRow(int id, float x, float y, float w, float labelW, float rowH,
                          String label, int value, int min, int max, String valueText) {
        float lineH = r.lineHeight(F_BODY);
        float smallH = r.lineHeight(F_SMALL);
        float cy = y + rowH * 0.5f;
        r.text(F_BODY, label, x, cy - lineH * 0.5f - 0.5f, C_TEXT[0], C_TEXT[1], C_TEXT[2], C_TEXT[3]);

        float valueW = 74f;
        float trackX = x + labelW;
        float trackW = Math.max(80f, w - labelW - valueW);
        float trackH = 5f;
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
        fill(trackX, trackY, trackW, trackH, trackH * 0.5f, C_TRACK);
        if (t > 0f) {
            float fw = Math.min(trackW, Math.max(trackH, knobX - trackX));
            fill(trackX, trackY, fw, trackH, trackH * 0.5f, (activeSlider == id || hovered) ? C_TEAL_LIGHT : C_TEAL);
        }
        float kr = (activeSlider == id || hovered) ? 8.5f : 7f;
        fill(knobX - kr, cy - kr, kr * 2f, kr * 2f, kr, C_KNOB);

        float vw = r.textWidth(F_SMALL, valueText);
        r.text(F_SMALL, valueText, x + w - vw, cy - smallH * 0.5f, C_ACCENT[0], C_ACCENT[1], C_ACCENT[2], C_ACCENT[3]);
        return value;
    }

    private boolean toggle(float x, float y, float w, float h, String label, boolean on) {
        float lineH = r.lineHeight(F_BODY);
        float bw = 78f;
        float bh = Math.min(28f, h);
        float bx = x + w - bw;
        float by = y + (h - bh) * 0.5f;
        r.text(F_BODY, label, x, y + (h - lineH) * 0.5f - 0.5f, C_TEXT[0], C_TEXT[1], C_TEXT[2], C_TEXT[3]);
        boolean hovered = inside(bx, by, bw, bh);
        if (on) {
            fill(bx, by, bw, bh, 8f, hovered ? C_GOLD_LIGHT : C_GOLD);
            fill(bx + 1.5f, by + 1.5f, bw - 3f, bh - 3f, 6.5f, hovered ? C_GREEN_HOVER : C_GREEN);
            float sh = r.lineHeight(F_SMALL);
            textC(F_SMALL, "ON", bx + bw * 0.5f, by + (bh - sh) * 0.5f, C_WHITE_TEXT);
        } else {
            fill(bx, by, bw, bh, 8f, hovered ? C_GOLD : C_BTN_BORDER);
            fill(bx + 1.5f, by + 1.5f, bw - 3f, bh - 3f, 6.5f, hovered ? C_BTN_HOVER : C_BTN);
            float sh = r.lineHeight(F_SMALL);
            textC(F_SMALL, "OFF", bx + bw * 0.5f, by + (bh - sh) * 0.5f, C_TEXT);
        }
        if (hovered && mousePressed) {
            mousePressed = false;
            host.uiClick();
            return true;
        }
        return false;
    }

    /** Decorative gold frame with corner ornaments around the main menu panorama. */
    private void screenFrame() {
        float m = 14f;
        float x = m, y = m, w = lw - m * 2f, h = lh - m * 2f;
        float[] line = rgb(0xc9a86a, 0.55f);
        fill(x, y, w, 1.5f, line);
        fill(x, y + h - 1.5f, w, 1.5f, line);
        fill(x, y, 1.5f, h, line);
        fill(x + w - 1.5f, y, 1.5f, h, line);
        // Inner thin frame.
        float[] inner = rgb(0xc9a86a, 0.22f);
        fill(x + 5f, y + 5f, w - 10f, 1f, inner);
        fill(x + 5f, y + h - 6f, w - 10f, 1f, inner);
        fill(x + 5f, y + 5f, 1f, h - 10f, inner);
        fill(x + w - 6f, y + 5f, 1f, h - 10f, inner);
        // Corner brackets.
        float len = 28f;
        float t = 2.5f;
        float[][] corners = {{x, y, 1, 1}, {x + w, y, -1, 1}, {x, y + h, 1, -1}, {x + w, y + h, -1, -1}};
        for (float[] c : corners) {
            float cxp = c[0], cyp = c[1], sx = c[2], sy = c[3];
            fill(Math.min(cxp, cxp + sx * len), cyp - (sy < 0 ? t : 0), len, t, C_GOLD);
            fill(cxp - (sx < 0 ? t : 0), Math.min(cyp, cyp + sy * len), t, len, C_GOLD);
            diamond(cxp - sx * 8f, cyp - sy * 8f, 4.5f, C_GOLD_LIGHT);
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

    private void drawMainMenu(PerformanceMonitor stats) {
        float cx = lw * 0.5f;
        // Soft fades so the title and buttons stay readable over the panorama.
        verticalFade(0f, lh * 0.44f, 0.32f, 0f);
        verticalFade(lh * 0.52f, lh, 0f, 0.42f);
        screenFrame();

        emblem(cx, lh * 0.13f, 1.15f);

        String title = "NEBULARPG";
        float titleY = lh * 0.205f;
        float tw = r.textWidth(F_TITLE, title);
        r.text(F_TITLE, title, cx - tw * 0.5f + 3f, titleY + 3f, 0, 0, 0, 0.6f);
        r.text(F_TITLE, title, cx - tw * 0.5f, titleY, C_CREAM[0], C_CREAM[1], C_CREAM[2], C_CREAM[3]);

        float subY = titleY + r.lineHeight(F_TITLE) + 2f;
        shadowTextC(F_SMALL, "Version " + version + "  ·  Voxel RPG Realm", cx, subY, C_SUBTITLE);

        // Ornament line under the subtitle.
        float oy = subY + r.lineHeight(F_SMALL) + 8f;
        float lineW = Math.min(260f, tw * 0.46f);
        float yLine = oy - 0.75f;
        fill(cx - lineW - 10f, yLine, lineW, 1.5f, C_GOLD_LINE);
        fill(cx + 10f, yLine, lineW, 1.5f, C_GOLD_LINE);
        diamond(cx, oy, 4f, C_GOLD_LIGHT);

        float bw = 340f;
        float bh = 46f;
        float gap = 12f;
        float bx = cx - bw * 0.5f;
        float by = lh * 0.52f;
        if (button(bx, by, bw, bh, "Play", BTN_PRIMARY, true)) {
            serversRoot = Screen.MAIN_MENU;
            setScreen(Screen.SERVERS);
        }
        by += bh + gap;
        if (button(bx, by, bw, bh, "Options", BTN_SECONDARY, true)) {
            optionsRoot = Screen.MAIN_MENU;
            setScreen(Screen.OPTIONS);
        }
        by += bh + gap;
        if (button(bx, by, bw, bh, "Quit", BTN_SECONDARY, true)) {
            host.quitGame();
            return;
        }

        shadowTextC(F_SMALL, "Press F3 for performance stats", cx, lh - 62f, C_HINT);
        if (stats != null) {
            double load = stats.getCpuLoadPercent();
            String loadText = load < 0 ? "N/A" : String.format(Locale.ROOT, "%.1f%%", load);
            String line = "CPU " + loadText + "  ·  FPS " + String.format(Locale.ROOT, "%.0f", stats.getFps())
                    + "  ·  " + String.format(Locale.ROOT, "%.1f ms", stats.getFrameMs());
            shadowTextC(F_SMALL, line, cx, lh - 40f, C_SUBTITLE);
        }
    }

    private void drawPause() {
        dim(0.58f);
        float cx = lw * 0.5f;
        float headH = r.lineHeight(F_HEADING);
        float pw = 460f;
        float bh = 42f;
        float gap = 10f;
        float ph = 22f + headH + 18f + 4f * bh + 3f * gap + 24f;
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
        button(bx, by, bw, bh, "Open to LAN", BTN_SECONDARY, false);
        by += bh + gap;
        if (button(bx, by, bw, bh, "Quit to Title", BTN_SECONDARY, true)) {
            optionsRoot = Screen.MAIN_MENU;
            setScreen(Screen.MAIN_MENU);
        }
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
        float bw = 156f;
        float bh = 27f;
        float bx = x + w - bw;
        float by = y + (h - bh) * 0.5f;
        boolean awaiting = rebinding && rebindAction == action;
        boolean hovered = !rebinding && inside(bx, by, bw, bh);

        if (hovered || awaiting) {
            fill(x - 8f, y + 0.5f, w + 16f, h - 1f, 6f, 1f, 1f, 1f, awaiting ? 0.07f : 0.035f);
        }
        float fh = r.lineHeight(F_BODY);
        r.text(F_BODY, GameSettings.ACTION_NAMES[action], x + 2f, y + (h - fh) * 0.5f - 0.5f,
                C_TEXT[0], C_TEXT[1], C_TEXT[2], C_TEXT[3]);

        float[] border = awaiting ? C_ACCENT : (hovered ? C_GOLD : C_CARD_BORDER);
        float[] bg = awaiting ? C_BADGE : (hovered ? C_BTN_HOVER : C_BADGE);
        fill(bx, by, bw, bh, 6f, border);
        fill(bx + 1.3f, by + 1.3f, bw - 2.6f, bh - 2.6f, 4.7f, bg);
        String label = awaiting ? "Press a key..." : GameSettings.keyName(settings.keys[action]);
        float sh = r.lineHeight(F_SMALL);
        float tw = r.textWidth(F_SMALL, label);
        float[] tc = awaiting ? C_ACCENT : C_TEXT;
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
            fill(contentX, cardY, contentW, cardH, 10f, C_CARD_BORDER);
            fill(contentX + 1.5f, cardY + 1.5f, contentW - 3f, cardH - 3f, 8.5f, C_CARD);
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
                float[] border = selected ? C_CARD_SELECTED_BORDER : (hovered ? C_GOLD : C_CARD_BORDER);
                float[] bg = selected ? C_CARD_SELECTED : (hovered ? C_BTN_HOVER : C_CARD);
                fill(x, cardY, cardW, cardH, 10f, border);
                fill(x + 1.5f, cardY + 1.5f, cardW - 3f, cardH - 3f, 8.5f, bg);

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

                if (mousePressed && hovered) {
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
        if (serverList.isRefreshing()) {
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
        float bgap = 12f;
        float btnW = (contentW - bgap * 2f) / 3f;
        ServerList.Entry chosen = list.isEmpty() ? null
                : list.get(Math.max(0, Math.min(selectedRealm, list.size() - 1)));
        if (button(contentX, by, btnW, bh, "Join Server", BTN_SECONDARY, chosen != null)) {
            if (chosen.online == null) {
                serverMessage = "Still checking " + chosen.info.name + "...";
            } else if (Boolean.FALSE.equals(chosen.online)) {
                serverMessage = chosen.info.name + " is offline. Choose another server.";
            } else if (chosen.versionIssue != null) {
                serverMessage = chosen.versionIssue;
            } else {
                serverMessage = "Connecting to " + chosen.info.name + "... Multiplayer is not available yet.";
            }
        }
        if (button(contentX + btnW + bgap, by, btnW, bh, "Refresh", BTN_SECONDARY, true)) {
            serverList.refresh(true);
            serverMessage = null;
        }
        if (button(contentX + (btnW + bgap) * 2f, by, btnW, bh, "Back", BTN_SECONDARY, true)) {
            backFromServers();
        }
    }

    // ---------------------------------------------------------------- F3 overlay

    public void drawDebug(PerformanceMonitor stats, Player player) {
        String[] lines = {
                "NebulaRPG " + version,
                String.format(Locale.ROOT, "FPS: %.0f  (%.2f ms per frame)", stats.getFps(), stats.getFrameMs()),
                String.format(Locale.ROOT, "XYZ: %.2f / %.2f / %.2f   Facing: %s (yaw %.1f, pitch %.1f)",
                        player.pos.x, player.pos.y, player.pos.z, facing(player), player.yaw, player.pitch),
                cpuLine(stats),
                gpuLine(stats),
                ramLine(stats)
        };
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
