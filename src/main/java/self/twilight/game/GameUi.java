package self.twilight.game;

import org.joml.Vector3f;

import java.util.Locale;

import static org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE;

/**
 * In-game menu system: main menu, pause menu, options, sound, settings and
 * controls screens, plus the F3 debug overlay. Drawn in logical pixels, where
 * a 720-pixel-high framebuffer is always 720 logical pixels tall.
 */
public class GameUi {
    public enum Screen { PLAYING, MAIN_MENU, PAUSE, OPTIONS, SOUNDS, SETTINGS, CONTROLS }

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

    private static final float[] C_PANEL = rgb(0x181b22, 0.97f);
    private static final float[] C_PANEL_BORDER = rgb(0x2d323d, 1f);
    private static final float[] C_TEXT = rgb(0xe8eaee, 1f);
    private static final float[] C_MUTED = rgb(0x8b919c, 1f);
    private static final float[] C_HINT = rgb(0xd7dbe3, 0.9f);
    private static final float[] C_BTN = rgb(0x262b34, 1f);
    private static final float[] C_BTN_HOVER = rgb(0x323945, 1f);
    private static final float[] C_BTN_BORDER = rgb(0x3a4150, 1f);
    private static final float[] C_BTN_BORDER_HOVER = rgb(0x4c5568, 1f);
    private static final float[] C_GREEN = rgb(0x23a55a, 1f);
    private static final float[] C_GREEN_HOVER = rgb(0x2bbd6b, 1f);
    private static final float[] C_GREEN_FG = rgb(0x4ade80, 1f);
    private static final float[] C_DARK_TEXT = rgb(0x07150d, 1f);
    private static final float[] C_DISABLED_BG = rgb(0x1b1e25, 1f);
    private static final float[] C_DISABLED_BORDER = rgb(0x242830, 1f);
    private static final float[] C_DISABLED_TEXT = rgb(0x5d6472, 1f);
    private static final float[] C_TRACK = rgb(0x2d323d, 1f);
    private static final float[] C_KNOB = rgb(0xf2f4f8, 1f);

    private final GameSettings settings;
    private final String version;
    private final Host host;
    private final UiRenderer r;

    private Screen screen = Screen.MAIN_MENU;
    private Screen optionsRoot = Screen.MAIN_MENU;
    private boolean rebinding;
    private int rebindAction = -1;
    private int activeSlider = -1;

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
    }

    /** True when the title panorama should be shown behind the current screen. */
    public boolean isPanorama() {
        if (screen == Screen.MAIN_MENU) return true;
        if (optionsRoot != Screen.MAIN_MENU) return false;
        return screen == Screen.OPTIONS || screen == Screen.SOUNDS || screen == Screen.SETTINGS || screen == Screen.CONTROLS;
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
                case OPTIONS, SOUNDS, SETTINGS, CONTROLS -> goBack();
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
            case SOUNDS, SETTINGS, CONTROLS -> setScreen(Screen.OPTIONS);
            default -> {
            }
        }
    }

    // ---------------------------------------------------------------- draw

    /**
     * @param leftPresses   number of left-button press events since the last frame
     * @param leftReleases  number of left-button release events since the last frame
     */
    public void draw(float width, float height, float mx, float my, boolean leftDown, int leftPresses, int leftReleases) {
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
            case MAIN_MENU -> drawMainMenu();
            case PAUSE -> drawPause();
            case OPTIONS -> drawOptions();
            case SOUNDS -> drawSounds();
            case SETTINGS -> drawSettings();
            case CONTROLS -> drawControls();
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

    private void dim(float alpha) {
        r.quad(0, 0, lw, lh, 0, 0, 0, alpha);
    }

    private void panel(float x, float y, float w, float h) {
        fill(x, y, w, h, 14f, C_PANEL_BORDER);
        fill(x + 1.5f, y + 1.5f, w - 3f, h - 3f, 12.5f, C_PANEL);
    }

    private void heading(String s, float cx, float y) {
        float w = r.textWidth(F_HEADING, s);
        r.text(F_HEADING, s, cx - w * 0.5f, y, C_TEXT[0], C_TEXT[1], C_TEXT[2], C_TEXT[3]);
    }

    private void shadowHeading(String s, float cx, float y) {
        float w = r.textWidth(F_HEADING, s);
        float x = cx - w * 0.5f;
        r.text(F_HEADING, s, x + 2f, y + 2f, 0, 0, 0, 0.55f);
        r.text(F_HEADING, s, x, y, C_TEXT[0], C_TEXT[1], C_TEXT[2], C_TEXT[3]);
    }

    private void textC(int font, String s, float cx, float y, float[] c) {
        float w = r.textWidth(font, s);
        r.text(font, s, cx - w * 0.5f, y, c[0], c[1], c[2], c[3]);
    }

    private void shadowTextC(int font, String s, float cx, float y, float[] c) {
        float w = r.textWidth(font, s);
        float x = cx - w * 0.5f;
        r.text(font, s, x + 2f, y + 2f, 0, 0, 0, 0.6f);
        r.text(font, s, x, y, c[0], c[1], c[2], c[3]);
    }

    private boolean button(float x, float y, float w, float h, String label, boolean primary, boolean enabled) {
        boolean hovered = enabled && inside(x, y, w, h);
        float[] bg;
        float[] border;
        float[] fg;
        if (!enabled) {
            bg = C_DISABLED_BG;
            border = C_DISABLED_BORDER;
            fg = C_DISABLED_TEXT;
        } else if (primary) {
            bg = hovered ? C_GREEN_HOVER : C_GREEN;
            border = hovered ? C_GREEN_FG : C_GREEN;
            fg = C_DARK_TEXT;
        } else {
            bg = hovered ? C_BTN_HOVER : C_BTN;
            border = hovered ? C_BTN_BORDER_HOVER : C_BTN_BORDER;
            fg = C_TEXT;
        }
        fill(x, y, w, h, 9f, border);
        fill(x + 1.5f, y + 1.5f, w - 3f, h - 3f, 7.5f, bg);
        float fh = r.lineHeight(F_BODY);
        textC(F_BODY, label, x + w * 0.5f, y + (h - fh) * 0.5f - 0.5f, fg);
        if (hovered && mousePressed) {
            mousePressed = false;
            host.uiClick();
            return true;
        }
        return false;
    }

    private int slider(int id, float x, float y, float w, String label, int value, int min, int max, String valueText) {
        float fh = r.lineHeight(F_BODY);
        r.text(F_BODY, label, x, y, C_TEXT[0], C_TEXT[1], C_TEXT[2], C_TEXT[3]);
        float vw = r.textWidth(F_BODY, valueText);
        r.text(F_BODY, valueText, x + w - vw, y, C_GREEN_FG[0], C_GREEN_FG[1], C_GREEN_FG[2], C_GREEN_FG[3]);

        float knobR = 8f;
        float trackX = x + knobR;
        float trackW = w - knobR * 2f;
        float trackY = y + fh + 9f;
        float trackH = 6f;
        boolean hovered = inside(x, trackY - 14f, w, trackH + 28f);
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
        float cy = trackY + trackH * 0.5f;
        fill(trackX, trackY, trackW, trackH, 3f, C_TRACK);
        if (t > 0f) {
            float fw = Math.min(trackW, Math.max(trackH, knobX - trackX));
            fill(trackX, trackY, fw, trackH, 3f, C_GREEN);
        }
        float kr = (activeSlider == id || hovered) ? knobR + 1.5f : knobR;
        fill(knobX - kr, cy - kr, kr * 2f, kr * 2f, kr, activeSlider == id ? C_GREEN_FG : C_KNOB);
        return value;
    }

    private boolean toggle(float x, float y, float w, String label, boolean on) {
        float fh = r.lineHeight(F_BODY);
        float bh = 30f;
        float bw = 96f;
        float bx = x + w - bw;
        float by = y - 1f;
        r.text(F_BODY, label, x, y, C_TEXT[0], C_TEXT[1], C_TEXT[2], C_TEXT[3]);
        boolean hovered = inside(bx, by, bw, bh);
        if (on) {
            float[] bg = hovered ? C_GREEN_HOVER : C_GREEN;
            fill(bx, by, bw, bh, 8f, C_GREEN_FG);
            fill(bx + 1.5f, by + 1.5f, bw - 3f, bh - 3f, 6.5f, bg);
            textC(F_BODY, "ON", bx + bw * 0.5f, by + (bh - fh) * 0.5f - 0.5f, C_DARK_TEXT);
        } else {
            fill(bx, by, bw, bh, 8f, hovered ? C_BTN_BORDER_HOVER : C_BTN_BORDER);
            fill(bx + 1.5f, by + 1.5f, bw - 3f, bh - 3f, 6.5f, hovered ? C_BTN_HOVER : C_BTN);
            textC(F_BODY, "OFF", bx + bw * 0.5f, by + (bh - fh) * 0.5f - 0.5f, C_TEXT);
        }
        if (hovered && mousePressed) {
            mousePressed = false;
            host.uiClick();
            return true;
        }
        return false;
    }

    private void drawMainMenu() {
        float cx = lw * 0.5f;
        r.quad(0, 0, lw, lh, 0, 0, 0, 0.10f);
        r.quad(0, 0, lw, lh * 0.34f, 0, 0, 0, 0.30f);

        float titleY = lh * 0.14f;
        String a = "NOT";
        String b = "MINECRAFT";
        float wa = r.textWidth(F_TITLE, a);
        float wb = r.textWidth(F_TITLE, b);
        float tx = cx - (wa + wb) * 0.5f;
        r.text(F_TITLE, a, tx + 3f, titleY + 3f, 0, 0, 0, 0.55f);
        r.text(F_TITLE, b, tx + wa + 3f, titleY + 3f, 0, 0, 0, 0.55f);
        r.text(F_TITLE, a, tx, titleY, C_TEXT[0], C_TEXT[1], C_TEXT[2], C_TEXT[3]);
        r.text(F_TITLE, b, tx + wa, titleY, C_GREEN_FG[0], C_GREEN_FG[1], C_GREEN_FG[2], C_GREEN_FG[3]);
        shadowTextC(F_SMALL, "Version " + version + "  \u00B7  A small voxel sandbox", cx,
                titleY + r.lineHeight(F_TITLE) + 2f, C_HINT);

        float bw = 360f;
        float bh = 44f;
        float gap = 12f;
        float bx = cx - bw * 0.5f;
        float by = lh * 0.42f;
        if (button(bx, by, bw, bh, "Play", true, true)) {
            host.startGame();
            setScreen(Screen.PLAYING);
        }
        by += bh + gap;
        if (button(bx, by, bw, bh, "Options...", false, true)) {
            optionsRoot = Screen.MAIN_MENU;
            setScreen(Screen.OPTIONS);
        }
        by += bh + gap;
        if (button(bx, by, bw, bh, "Quit", false, true)) {
            host.quitGame();
            return;
        }
        shadowTextC(F_SMALL, "Press F3 in game for performance stats", cx, lh - 38f, C_HINT);
    }

    private void drawPause() {
        dim(0.55f);
        float cx = lw * 0.5f;
        shadowHeading("Game Menu", cx, lh * 0.15f);

        float bw = 360f;
        float bh = 42f;
        float gap = 10f;
        float bx = cx - bw * 0.5f;
        float by = lh * 0.27f;
        if (button(bx, by, bw, bh, "Back to Game", true, true)) {
            setScreen(Screen.PLAYING);
        }
        by += bh + gap;
        if (button(bx, by, bw, bh, "Options...", false, true)) {
            optionsRoot = Screen.PAUSE;
            setScreen(Screen.OPTIONS);
        }
        by += bh + gap;
        button(bx, by, bw, bh, "Open to LAN", false, false);
        by += bh + gap;
        if (button(bx, by, bw, bh, "Quit to Title", false, true)) {
            optionsRoot = Screen.MAIN_MENU;
            setScreen(Screen.MAIN_MENU);
        }
    }

    private void drawOptions() {
        dim(0.5f);
        float headH = r.lineHeight(F_HEADING);
        float pw = 440f;
        float bh = 42f;
        float gap = 10f;
        float ph = 22f + headH + 14f + 4f * bh + 3f * gap + 22f;
        float px = (lw - pw) * 0.5f;
        float py = (lh - ph) * 0.5f;
        panel(px, py, pw, ph);
        heading("Options", lw * 0.5f, py + 20f);

        float bx = lw * 0.5f - 170f;
        float bw = 340f;
        float by = py + 20f + headH + 14f;
        if (button(bx, by, bw, bh, "Sound...", false, true)) setScreen(Screen.SOUNDS);
        by += bh + gap;
        if (button(bx, by, bw, bh, "Settings...", false, true)) setScreen(Screen.SETTINGS);
        by += bh + gap;
        if (button(bx, by, bw, bh, "Controls...", false, true)) setScreen(Screen.CONTROLS);
        by += bh + gap;
        if (button(bx, by, bw, bh, "Back", false, true)) goBack();
    }

    private void drawSounds() {
        dim(0.5f);
        float headH = r.lineHeight(F_HEADING);
        float pw = 560f;
        float rowH = 52f;
        float bh = 40f;
        float ph = 22f + headH + 12f + 6f * rowH + 12f + bh + 22f;
        float px = (lw - pw) * 0.5f;
        float py = (lh - ph) * 0.5f;
        panel(px, py, pw, ph);
        heading("Sound", lw * 0.5f, py + 20f);

        float sx = px + 36f;
        float sw = pw - 72f;
        float y = py + 20f + headH + 12f;
        settings.volMaster = slider(SL_MASTER, sx, y, sw, "Master Volume", settings.volMaster, 0, 100, settings.volMaster + "%");
        y += rowH;
        settings.volMusic = slider(SL_MUSIC, sx, y, sw, "Music", settings.volMusic, 0, 100, settings.volMusic + "%");
        y += rowH;
        settings.volBlocks = slider(SL_BLOCKS, sx, y, sw, "Blocks", settings.volBlocks, 0, 100, settings.volBlocks + "%");
        y += rowH;
        settings.volEffects = slider(SL_EFFECTS, sx, y, sw, "Effects (steps, landing)", settings.volEffects, 0, 100, settings.volEffects + "%");
        y += rowH;
        settings.volAmbient = slider(SL_AMBIENT, sx, y, sw, "Ambient", settings.volAmbient, 0, 100, settings.volAmbient + "%");
        y += rowH;
        settings.volUi = slider(SL_UI, sx, y, sw, "User Interface", settings.volUi, 0, 100, settings.volUi + "%");

        float by = py + ph - 22f - bh;
        if (button(lw * 0.5f - 100f, by, 200f, bh, "Back", false, true)) goBack();
    }

    private void drawSettings() {
        dim(0.5f);
        float headH = r.lineHeight(F_HEADING);
        float pw = 600f;
        float slH = 52f;
        float tgH = 44f;
        float bh = 40f;
        float ph = 22f + headH + 12f + 3f * slH + 2f * tgH + 12f + bh + 22f;
        float px = (lw - pw) * 0.5f;
        float py = (lh - ph) * 0.5f;
        panel(px, py, pw, ph);
        heading("Settings", lw * 0.5f, py + 20f);

        float sx = px + 36f;
        float sw = pw - 72f;
        float y = py + 20f + headH + 12f;
        settings.fov = slider(SL_FOV, sx, y, sw, "Field of View", settings.fov, 50, 110, settings.fov + "\u00B0");
        y += slH;
        settings.renderDistance = slider(SL_DISTANCE, sx, y, sw, "Render Distance", settings.renderDistance, 2, 8, settings.renderDistance + " chunks");
        y += slH;
        settings.brightness = slider(SL_BRIGHTNESS, sx, y, sw, "Brightness", settings.brightness, 50, 150, settings.brightness + "%");
        y += slH;
        if (toggle(sx, y + 4f, sw, "Fullscreen", settings.fullscreen)) {
            settings.fullscreen = !settings.fullscreen;
            host.videoChanged();
            settings.save();
        }
        y += tgH;
        if (toggle(sx, y + 4f, sw, "VSync", settings.vsync)) {
            settings.vsync = !settings.vsync;
            host.videoChanged();
            settings.save();
        }

        float by = py + ph - 22f - bh;
        if (button(lw * 0.5f - 100f, by, 200f, bh, "Back", false, true)) goBack();
    }

    private void drawControls() {
        dim(0.5f);
        float headH = r.lineHeight(F_HEADING);
        float smallH = r.lineHeight(F_SMALL);
        float pw = 640f;
        float rowH = 34f;
        float bh = 40f;
        float ph = 18f + headH + 2f + smallH + 10f + GameSettings.ACTION_COUNT * rowH + 10f + bh + 20f;
        float px = (lw - pw) * 0.5f;
        float py = (lh - ph) * 0.5f;
        panel(px, py, pw, ph);
        heading("Controls", lw * 0.5f, py + 18f);
        String hint = rebinding
                ? "Press a key or mouse button...  (Esc cancels)"
                : "Click a binding, then press a key or mouse button. Esc cancels.";
        textC(F_SMALL, hint, lw * 0.5f, py + 18f + headH + 2f, rebinding ? C_GREEN_FG : C_MUTED);

        float rowX = px + 32f;
        float rowW = pw - 64f;
        float y = py + 18f + headH + 2f + smallH + 10f;
        for (int i = 0; i < GameSettings.ACTION_COUNT; i++) {
            drawKeybindRow(i, rowX, y, rowW, rowH - 4f);
            y += rowH;
        }

        float by = py + ph - 20f - bh;
        if (button(rowX, by, 280f, bh, "Reset Defaults", false, true)) {
            settings.resetKeyDefaults();
            settings.save();
            cancelRebind();
        }
        if (button(rowX + rowW - 280f, by, 280f, bh, "Back", false, true)) goBack();
    }

    private void drawKeybindRow(int action, float x, float y, float w, float h) {
        float bw = 170f;
        float bh = 28f;
        float bx = x + w - bw;
        float by = y + (h - bh) * 0.5f;
        boolean awaiting = rebinding && rebindAction == action;
        boolean hovered = !rebinding && inside(bx, by, bw, bh);

        if (hovered) {
            r.quad(x - 8f, y - 1f, w + 16f, h + 2f, 1f, 1f, 1f, 0.04f);
        }
        float fh = r.lineHeight(F_BODY);
        r.text(F_BODY, GameSettings.ACTION_NAMES[action], x, y + (h - fh) * 0.5f - 0.5f,
                C_TEXT[0], C_TEXT[1], C_TEXT[2], C_TEXT[3]);

        float[] border = awaiting ? C_GREEN_FG : (hovered ? C_BTN_BORDER_HOVER : C_BTN_BORDER);
        float[] bg = awaiting ? C_PANEL : (hovered ? C_BTN_HOVER : C_BTN);
        fill(bx, by, bw, bh, 8f, border);
        fill(bx + 1.5f, by + 1.5f, bw - 3f, bh - 3f, 6.5f, bg);
        String label = awaiting ? "Press a key..." : GameSettings.keyName(settings.keys[action]);
        float sh = r.lineHeight(F_SMALL);
        float tw = r.textWidth(F_SMALL, label);
        float[] tc = awaiting ? C_GREEN_FG : C_TEXT;
        r.text(F_SMALL, label, bx + (bw - tw) * 0.5f, by + (bh - sh) * 0.5f,
                tc[0], tc[1], tc[2], tc[3]);

        if (hovered && mousePressed) {
            mousePressed = false;
            startRebind(action);
        }
    }

    // ---------------------------------------------------------------- F3 overlay

    public void drawDebug(PerformanceMonitor stats, Player player) {
        String[] lines = {
                "NotMineCraft " + version,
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
