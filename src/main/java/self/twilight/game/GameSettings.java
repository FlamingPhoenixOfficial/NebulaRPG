package self.twilight.game;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Properties;

import static org.lwjgl.glfw.GLFW.*;

/** Persistent game settings: key binds, audio volumes and graphics options. */
public class GameSettings {
    public static final int ACTION_FORWARD = 0;
    public static final int ACTION_BACK = 1;
    public static final int ACTION_LEFT = 2;
    public static final int ACTION_RIGHT = 3;
    public static final int ACTION_JUMP = 4;
    public static final int ACTION_RESPAWN = 5;
    public static final int ACTION_BREAK = 6;
    public static final int ACTION_PLACE = 7;
    public static final int ACTION_DEBUG = 8;
    public static final int ACTION_COUNT = 9;

    public static final String[] ACTION_NAMES = {
            "Move Forward", "Move Backward", "Move Left", "Move Right",
            "Jump", "Respawn", "Break Block", "Place Block", "Toggle Debug Info"
    };
    private static final String[] ACTION_KEYS = {
            "forward", "back", "left", "right", "jump", "respawn", "break", "place", "debug"
    };
    private static final int[] DEFAULTS = {
            GLFW_KEY_W, GLFW_KEY_S, GLFW_KEY_A, GLFW_KEY_D, GLFW_KEY_SPACE, GLFW_KEY_R,
            mouseCode(GLFW_MOUSE_BUTTON_LEFT), mouseCode(GLFW_MOUSE_BUTTON_RIGHT), GLFW_KEY_F3
    };

    /** Mouse buttons are stored as negative codes so they cannot collide with GLFW key codes. */
    public static int mouseCode(int button) {
        return -button - 1;
    }

    public static boolean isMouse(int code) {
        return code < 0;
    }

    public static int mouseButton(int code) {
        return -code - 1;
    }

    public final int[] keys = DEFAULTS.clone();

    // Audio volumes, 0..100.
    public int volMaster = 80;
    public int volMusic = 25;
    public int volBlocks = 85;
    public int volEffects = 65;
    public int volAmbient = 45;
    public int volUi = 65;

    // Graphics.
    public int fov = 70;
    public int renderDistance = 8;
    public int brightness = 100; // percent
    public boolean fullscreen = false;
    public boolean vsync = true;

    private static Path configPath() {
        return Path.of(System.getProperty("user.home"), ".notminecraft", "game.properties");
    }

    public void resetKeyDefaults() {
        System.arraycopy(DEFAULTS, 0, keys, 0, keys.length);
    }

    /** Assigns a binding. If another action already uses the code, the two actions swap binds. */
    public void setKey(int action, int code) {
        int previous = keys[action];
        for (int i = 0; i < keys.length; i++) {
            if (i != action && keys[i] == code) {
                keys[i] = previous;
            }
        }
        keys[action] = code;
    }

    public void load() {
        Path path = configPath();
        if (!Files.isRegularFile(path)) return;
        Properties p = new Properties();
        try (InputStream in = Files.newInputStream(path)) {
            p.load(in);
        } catch (IOException e) {
            System.err.println("Could not read settings: " + e.getMessage());
            return;
        }
        for (int i = 0; i < keys.length; i++) {
            keys[i] = parseInt(p.getProperty("keys." + ACTION_KEYS[i]), keys[i]);
        }
        volMaster = clamp(parseInt(p.getProperty("audio.master"), volMaster), 0, 100);
        volMusic = clamp(parseInt(p.getProperty("audio.music"), volMusic), 0, 100);
        volBlocks = clamp(parseInt(p.getProperty("audio.blocks"), volBlocks), 0, 100);
        volEffects = clamp(parseInt(p.getProperty("audio.effects"), volEffects), 0, 100);
        volAmbient = clamp(parseInt(p.getProperty("audio.ambient"), volAmbient), 0, 100);
        volUi = clamp(parseInt(p.getProperty("audio.ui"), volUi), 0, 100);
        fov = clamp(parseInt(p.getProperty("gfx.fov"), fov), 50, 110);
        renderDistance = clamp(parseInt(p.getProperty("gfx.renderDistance"), renderDistance), 2, 8);
        brightness = clamp(parseInt(p.getProperty("gfx.brightness"), brightness), 50, 150);
        fullscreen = Boolean.parseBoolean(p.getProperty("gfx.fullscreen", Boolean.toString(fullscreen)));
        vsync = Boolean.parseBoolean(p.getProperty("gfx.vsync", Boolean.toString(vsync)));
    }

    public void save() {
        Properties p = new Properties();
        for (int i = 0; i < keys.length; i++) {
            p.setProperty("keys." + ACTION_KEYS[i], Integer.toString(keys[i]));
        }
        p.setProperty("audio.master", Integer.toString(volMaster));
        p.setProperty("audio.music", Integer.toString(volMusic));
        p.setProperty("audio.blocks", Integer.toString(volBlocks));
        p.setProperty("audio.effects", Integer.toString(volEffects));
        p.setProperty("audio.ambient", Integer.toString(volAmbient));
        p.setProperty("audio.ui", Integer.toString(volUi));
        p.setProperty("gfx.fov", Integer.toString(fov));
        p.setProperty("gfx.renderDistance", Integer.toString(renderDistance));
        p.setProperty("gfx.brightness", Integer.toString(brightness));
        p.setProperty("gfx.fullscreen", Boolean.toString(fullscreen));
        p.setProperty("gfx.vsync", Boolean.toString(vsync));
        Path path = configPath();
        try {
            Files.createDirectories(path.getParent());
            try (OutputStream out = Files.newOutputStream(path)) {
                p.store(out, "NotMineCraft settings");
            }
        } catch (IOException e) {
            System.err.println("Could not write settings: " + e.getMessage());
        }
    }

    private static int parseInt(String s, int fallback) {
        if (s == null) return fallback;
        try {
            return Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static int clamp(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }

    /** Human-readable name for a key or mouse binding code. */
    public static String keyName(int code) {
        if (isMouse(code)) {
            int b = mouseButton(code);
            return switch (b) {
                case GLFW_MOUSE_BUTTON_LEFT -> "Mouse Left";
                case GLFW_MOUSE_BUTTON_RIGHT -> "Mouse Right";
                case GLFW_MOUSE_BUTTON_MIDDLE -> "Mouse Middle";
                default -> "Mouse " + (b + 1);
            };
        }
        switch (code) {
            case GLFW_KEY_SPACE: return "Space";
            case GLFW_KEY_ESCAPE: return "Esc";
            case GLFW_KEY_TAB: return "Tab";
            case GLFW_KEY_ENTER: return "Enter";
            case GLFW_KEY_BACKSPACE: return "Backspace";
            case GLFW_KEY_DELETE: return "Delete";
            case GLFW_KEY_INSERT: return "Insert";
            case GLFW_KEY_HOME: return "Home";
            case GLFW_KEY_END: return "End";
            case GLFW_KEY_PAGE_UP: return "Page Up";
            case GLFW_KEY_PAGE_DOWN: return "Page Down";
            case GLFW_KEY_LEFT_SHIFT: return "Left Shift";
            case GLFW_KEY_RIGHT_SHIFT: return "Right Shift";
            case GLFW_KEY_LEFT_CONTROL: return "Left Ctrl";
            case GLFW_KEY_RIGHT_CONTROL: return "Right Ctrl";
            case GLFW_KEY_LEFT_ALT: return "Left Alt";
            case GLFW_KEY_RIGHT_ALT: return "Right Alt";
            case GLFW_KEY_CAPS_LOCK: return "Caps Lock";
            case GLFW_KEY_UP: return "Up Arrow";
            case GLFW_KEY_DOWN: return "Down Arrow";
            case GLFW_KEY_LEFT: return "Left Arrow";
            case GLFW_KEY_RIGHT: return "Right Arrow";
            case GLFW_KEY_F1: return "F1";
            case GLFW_KEY_F2: return "F2";
            case GLFW_KEY_F3: return "F3";
            case GLFW_KEY_F4: return "F4";
            case GLFW_KEY_F5: return "F5";
            case GLFW_KEY_F6: return "F6";
            case GLFW_KEY_F7: return "F7";
            case GLFW_KEY_F8: return "F8";
            case GLFW_KEY_F9: return "F9";
            case GLFW_KEY_F10: return "F10";
            case GLFW_KEY_F11: return "F11";
            case GLFW_KEY_F12: return "F12";
            case GLFW_KEY_MINUS: return "-";
            case GLFW_KEY_EQUAL: return "=";
            case GLFW_KEY_LEFT_BRACKET: return "[";
            case GLFW_KEY_RIGHT_BRACKET: return "]";
            case GLFW_KEY_BACKSLASH: return "\\";
            case GLFW_KEY_SEMICOLON: return ";";
            case GLFW_KEY_APOSTROPHE: return "'";
            case GLFW_KEY_GRAVE_ACCENT: return "`";
            case GLFW_KEY_COMMA: return ",";
            case GLFW_KEY_PERIOD: return ".";
            case GLFW_KEY_SLASH: return "/";
            default:
                try {
                    String name = glfwGetKeyName(code, 0);
                    if (name != null && !name.isEmpty()) {
                        if (name.length() == 1) return name.toUpperCase(Locale.ROOT);
                        return Character.toUpperCase(name.charAt(0)) + name.substring(1);
                    }
                } catch (Throwable ignored) {
                    // GLFW not ready or no name for this key.
                }
                return "Key " + code;
        }
    }
}
