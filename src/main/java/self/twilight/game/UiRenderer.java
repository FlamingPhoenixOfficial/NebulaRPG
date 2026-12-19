package self.twilight.game;

import org.lwjgl.BufferUtils;

import javax.imageio.ImageIO;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.FloatBuffer;

import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL12.GL_CLAMP_TO_EDGE;
import static org.lwjgl.opengl.GL13.GL_TEXTURE0;
import static org.lwjgl.opengl.GL13.glActiveTexture;
import static org.lwjgl.opengl.GL15.*;
import static org.lwjgl.opengl.GL20.*;
import static org.lwjgl.opengl.GL30.*;

/**
 * Screen-space 2D renderer for the in-game menus. Draws rounded rectangles and
 * text in logical pixels (a 720-pixel-tall viewport is always 720 logical pixels).
 */
public class UiRenderer {
    public static final int FONT_SMALL = 0;
    public static final int FONT_BODY = 1;
    public static final int FONT_HEADING = 2;
    public static final int FONT_TITLE = 3;

    private static final float[] FONT_SIZES = {14f, 18f, 27f, 66f};
    private static final int[] FONT_STYLES = {Font.PLAIN, Font.PLAIN, Font.BOLD, Font.BOLD};
    private static final String BODY_FAMILY = pickFont("Segoe UI", "SansSerif");
    private static final String DISPLAY_FAMILY = pickFont("Palatino Linotype", "Book Antiqua", "Georgia", "Serif");

    private static String pickFont(String... names) {
        java.util.Set<String> available = new java.util.HashSet<>(java.util.Arrays.asList(
                java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames()));
        for (String name : names) {
            if (available.contains(name)) return name;
        }
        return Font.SERIF;
    }
    private static final int FIRST_CHAR = 32;
    private static final int LAST_CHAR = 255;
    private static final int GLYPH_COUNT = LAST_CHAR - FIRST_CHAR + 1;
    private static final int ATLAS_WIDTH = 1024;
    private static final int FLOATS_PER_VERTEX = 8;

    private static final String VS = """
            #version 330 core
            layout(location = 0) in vec2 aPos;
            layout(location = 1) in vec2 aUV;
            layout(location = 2) in vec4 aColor;
            uniform vec2 uHalf;
            out vec2 vUV;
            out vec4 vColor;
            void main() {
                gl_Position = vec4(aPos.x / uHalf.x - 1.0, 1.0 - aPos.y / uHalf.y, 0.0, 1.0);
                vUV = aUV;
                vColor = aColor;
            }
            """;
    private static final String FS = """
            #version 330 core
            in vec2 vUV;
            in vec4 vColor;
            uniform sampler2D uTex;
            out vec4 FragColor;
            void main() {
                FragColor = texture(uTex, vUV) * vColor;
            }
            """;

    private static class Glyph {
        float u0, v0, u1, v1;
        float advance;
        int px, py, pw, ph;
    }

    private static class FontInfo {
        Glyph[] glyphs = new Glyph[GLYPH_COUNT];
        float lineHeight;
    }

    private final int program;
    private final int vao;
    private final int vbo;
    private final int uHalfLoc;
    private final int uTexLoc;
    private int texture;
    private float scale = 1f;
    private int bakedKey = -1;
    private final FontInfo[] fonts = new FontInfo[FONT_SIZES.length];
    private float whiteU = 0.5f;
    private float whiteV = 0.5f;

    private float logicalW = 1280f;
    private float logicalH = 720f;
    private FloatBuffer buffer = BufferUtils.createFloatBuffer(4096 * FLOATS_PER_VERTEX);
    private final FloatBuffer backdropBuffer = BufferUtils.createFloatBuffer(6 * FLOATS_PER_VERTEX);
    private int vertexCount = 0;
    private int menuBackground;
    private int menuBackgroundW;
    private int menuBackgroundH;

    public UiRenderer() {
        program = createProgram();
        uHalfLoc = glGetUniformLocation(program, "uHalf");
        uTexLoc = glGetUniformLocation(program, "uTex");

        vao = glGenVertexArrays();
        vbo = glGenBuffers();
        glBindVertexArray(vao);
        glBindBuffer(GL_ARRAY_BUFFER, vbo);
        int stride = FLOATS_PER_VERTEX * Float.BYTES;
        glVertexAttribPointer(0, 2, GL_FLOAT, false, stride, 0L);
        glEnableVertexAttribArray(0);
        glVertexAttribPointer(1, 2, GL_FLOAT, false, stride, 2L * Float.BYTES);
        glEnableVertexAttribArray(1);
        glVertexAttribPointer(2, 4, GL_FLOAT, false, stride, 4L * Float.BYTES);
        glEnableVertexAttribArray(2);
        glBindVertexArray(0);

        ensureScale(1f);
        loadMenuBackground("/backgrounds/main_menu.png");
    }

    private void loadMenuBackground(String resource) {
        try (InputStream in = UiRenderer.class.getResourceAsStream(resource)) {
            if (in == null) return;
            BufferedImage img = ImageIO.read(in);
            if (img == null) return;
            int w = img.getWidth();
            int h = img.getHeight();
            ByteBuffer pixels = BufferUtils.createByteBuffer(w * h * 4);
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    int argb = img.getRGB(x, y);
                    pixels.put((byte) ((argb >> 16) & 0xFF));
                    pixels.put((byte) ((argb >> 8) & 0xFF));
                    pixels.put((byte) (argb & 0xFF));
                    pixels.put((byte) ((argb >>> 24) & 0xFF));
                }
            }
            pixels.flip();
            int id = glGenTextures();
            glBindTexture(GL_TEXTURE_2D, id);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
            glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, w, h, 0, GL_RGBA, GL_UNSIGNED_BYTE, pixels);
            glBindTexture(GL_TEXTURE_2D, 0);
            menuBackground = id;
            menuBackgroundW = w;
            menuBackgroundH = h;
        } catch (Exception e) {
            menuBackground = 0;
        }
    }

    public boolean hasMenuBackground() {
        return menuBackground != 0;
    }

    /**
     * Draws the main menu backdrop as a cover-fit painted scene with slow drift
     * and a small mouse parallax. Call before begin().
     */
    public void drawMenuBackdrop(double time, float lw, float lh, float mouseX, float mouseY) {
        if (menuBackground == 0) return;
        float imgAspect = menuBackgroundW / (float) menuBackgroundH;
        float screenAspect = lw / Math.max(1f, lh);
        float baseW;
        float baseH;
        if (imgAspect > screenAspect) {
            baseH = lh;
            baseW = lh * imgAspect;
        } else {
            baseW = lw;
            baseH = lw / imgAspect;
        }
        float zoom = 1.09f + 0.012f * (float) Math.sin(time * 0.05);
        float w = baseW * zoom;
        float h = baseH * zoom;
        float mx = mouseX / Math.max(1f, lw) - 0.5f;
        float my = mouseY / Math.max(1f, lh) - 0.5f;
        float driftX = (float) (Math.sin(time * 0.08) * 10.0 + Math.sin(time * 0.031) * 6.0);
        float driftY = (float) (Math.sin(time * 0.057) * 5.0 + Math.cos(time * 0.023) * 3.0);
        float x = (lw - w) * 0.5f + driftX - mx * 16f;
        float y = (lh - h) * 0.5f + driftY - my * 10f;
        drawBackdropTexture(x, y, w, h, lw, lh);
    }

    private void drawBackdropTexture(float x, float y, float w, float h, float lw, float lh) {
        float[] v = {
                x, y, 0f, 0f, 1f, 1f, 1f, 1f,
                x + w, y, 1f, 0f, 1f, 1f, 1f, 1f,
                x + w, y + h, 1f, 1f, 1f, 1f, 1f, 1f,
                x, y, 0f, 0f, 1f, 1f, 1f, 1f,
                x + w, y + h, 1f, 1f, 1f, 1f, 1f, 1f,
                x, y + h, 0f, 1f, 1f, 1f, 1f, 1f
        };
        backdropBuffer.clear();
        backdropBuffer.put(v);
        backdropBuffer.flip();
        glUseProgram(program);
        glUniform2f(uHalfLoc, lw * 0.5f, lh * 0.5f);
        glUniform1i(uTexLoc, 0);
        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D, menuBackground);
        glBindVertexArray(vao);
        glBindBuffer(GL_ARRAY_BUFFER, vbo);
        glBufferData(GL_ARRAY_BUFFER, backdropBuffer, GL_STREAM_DRAW);
        glDrawArrays(GL_TRIANGLES, 0, 6);
        glBindVertexArray(0);
        glBindTexture(GL_TEXTURE_2D, 0);
    }

    private static int createProgram() {
        int vs = compile(GL_VERTEX_SHADER, VS);
        int fs = compile(GL_FRAGMENT_SHADER, FS);
        int program = glCreateProgram();
        glAttachShader(program, vs);
        glAttachShader(program, fs);
        glLinkProgram(program);
        if (glGetProgrami(program, GL_LINK_STATUS) == 0) {
            throw new IllegalStateException("UI shader link failed: " + glGetProgramInfoLog(program));
        }
        glDeleteShader(vs);
        glDeleteShader(fs);
        return program;
    }

    private static int compile(int type, String source) {
        int shader = glCreateShader(type);
        glShaderSource(shader, source);
        glCompileShader(shader);
        if (glGetShaderi(shader, GL_COMPILE_STATUS) == 0) {
            throw new IllegalStateException("UI shader compile failed: " + glGetShaderInfoLog(shader));
        }
        return shader;
    }

    /** Sets the UI scale (framebuffer pixels per logical pixel) and re-bakes the font atlas if needed. */
    public void ensureScale(float wanted) {
        int key = Math.max(20, Math.round(wanted * 20f));
        if (key == bakedKey) return;
        bakedKey = key;
        scale = key / 20f;
        rebuildAtlas();
    }

    public float scale() {
        return scale;
    }

    public float lineHeight(int font) {
        return fonts[font].lineHeight;
    }

    public float textWidth(int font, String text) {
        if (text == null) return 0f;
        FontInfo info = fonts[font];
        float w = 0f;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c < FIRST_CHAR || c > LAST_CHAR) c = '?';
            w += info.glyphs[c - FIRST_CHAR].advance;
        }
        return w;
    }

    private void rebuildAtlas() {
        BufferedImage scratch = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
        Graphics2D sg = scratch.createGraphics();
        Font[] awtFonts = new Font[FONT_SIZES.length];
        FontMetrics[] metrics = new FontMetrics[FONT_SIZES.length];
        int[] cellH = new int[FONT_SIZES.length];
        for (int f = 0; f < FONT_SIZES.length; f++) {
            int px = Math.max(8, Math.round(FONT_SIZES[f] * scale));
            String family = f == FONT_SMALL || f == FONT_BODY ? BODY_FAMILY : DISPLAY_FAMILY;
            awtFonts[f] = new Font(family, FONT_STYLES[f], px);
            metrics[f] = sg.getFontMetrics(awtFonts[f]);
            cellH[f] = metrics[f].getAscent() + metrics[f].getDescent() + 2;
        }
        sg.dispose();

        int cursorY = 0;
        for (int f = 0; f < FONT_SIZES.length; f++) {
            FontInfo info = new FontInfo();
            info.lineHeight = cellH[f] / scale;
            int rowX = 0;
            int rowY = cursorY;
            for (int i = 0; i < GLYPH_COUNT; i++) {
                char c = (char) (FIRST_CHAR + i);
                int adv = metrics[f].charWidth(c);
                int w = Math.max(1, adv) + 2;
                if (rowX + w > ATLAS_WIDTH) {
                    rowX = 0;
                    rowY += cellH[f];
                }
                Glyph g = new Glyph();
                g.px = rowX;
                g.py = rowY;
                g.pw = w;
                g.ph = cellH[f];
                g.advance = adv / scale;
                info.glyphs[i] = g;
                rowX += w + 1;
            }
            cursorY = rowY + cellH[f] + 6;
            fonts[f] = info;
        }
        int whiteY = cursorY;
        int atlasH = whiteY + 8;

        BufferedImage img = new BufferedImage(ATLAS_WIDTH, atlasH, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setColor(java.awt.Color.WHITE);
        for (int f = 0; f < FONT_SIZES.length; f++) {
            g.setFont(awtFonts[f]);
            int ascent = metrics[f].getAscent();
            for (int i = 0; i < GLYPH_COUNT; i++) {
                char c = (char) (FIRST_CHAR + i);
                Glyph gl = fonts[f].glyphs[i];
                if (c != ' ') {
                    g.drawString(String.valueOf(c), gl.px, gl.py + 1 + ascent);
                }
                gl.u0 = gl.px / (float) ATLAS_WIDTH;
                gl.u1 = (gl.px + gl.pw) / (float) ATLAS_WIDTH;
                gl.v0 = gl.py / (float) atlasH;
                gl.v1 = (gl.py + gl.ph) / (float) atlasH;
            }
        }
        g.fillRect(0, whiteY, 8, 6);
        g.dispose();
        whiteU = 3f / ATLAS_WIDTH;
        whiteV = (whiteY + 3f) / atlasH;

        ByteBuffer pixels = BufferUtils.createByteBuffer(ATLAS_WIDTH * atlasH * 4);
        for (int y = 0; y < atlasH; y++) {
            for (int x = 0; x < ATLAS_WIDTH; x++) {
                int argb = img.getRGB(x, y);
                pixels.put((byte) ((argb >> 16) & 0xFF));
                pixels.put((byte) ((argb >> 8) & 0xFF));
                pixels.put((byte) (argb & 0xFF));
                pixels.put((byte) ((argb >>> 24) & 0xFF));
            }
        }
        pixels.flip();

        if (texture == 0) texture = glGenTextures();
        glBindTexture(GL_TEXTURE_2D, texture);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, ATLAS_WIDTH, atlasH, 0, GL_RGBA, GL_UNSIGNED_BYTE, pixels);
    }

    public void begin(float logicalWidth, float logicalHeight) {
        logicalW = logicalWidth;
        logicalH = logicalHeight;
        vertexCount = 0;
    }

    public void flush() {
        if (vertexCount == 0) return;
        glUseProgram(program);
        glUniform2f(uHalfLoc, logicalW * 0.5f, logicalH * 0.5f);
        glUniform1i(uTexLoc, 0);
        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D, texture);
        glBindVertexArray(vao);
        glBindBuffer(GL_ARRAY_BUFFER, vbo);
        buffer.position(0);
        buffer.limit(vertexCount * FLOATS_PER_VERTEX);
        glBufferData(GL_ARRAY_BUFFER, buffer, GL_STREAM_DRAW);
        buffer.clear();
        glDrawArrays(GL_TRIANGLES, 0, vertexCount);
        glBindVertexArray(0);
        vertexCount = 0;
    }

    private void ensure(int extraVerts) {
        if ((vertexCount + extraVerts) * FLOATS_PER_VERTEX > buffer.capacity()) {
            int newCap = Math.max(buffer.capacity() * 2, (vertexCount + extraVerts) * FLOATS_PER_VERTEX);
            FloatBuffer bigger = BufferUtils.createFloatBuffer(newCap);
            buffer.position(0);
            buffer.limit(vertexCount * FLOATS_PER_VERTEX);
            bigger.put(buffer);
            bigger.clear();
            buffer = bigger;
        }
    }

    private void vertex(float x, float y, float u, float v, float r, float g, float b, float a) {
        int i = vertexCount * FLOATS_PER_VERTEX;
        buffer.put(i, x);
        buffer.put(i + 1, y);
        buffer.put(i + 2, u);
        buffer.put(i + 3, v);
        buffer.put(i + 4, r);
        buffer.put(i + 5, g);
        buffer.put(i + 6, b);
        buffer.put(i + 7, a);
        vertexCount++;
    }

    private void solidTri(float x1, float y1, float x2, float y2, float x3, float y3, float r, float g, float b, float a) {
        ensure(3);
        vertex(x1, y1, whiteU, whiteV, r, g, b, a);
        vertex(x2, y2, whiteU, whiteV, r, g, b, a);
        vertex(x3, y3, whiteU, whiteV, r, g, b, a);
    }

    private void solidQuad(float x, float y, float w, float h, float r, float g, float b, float a) {
        ensure(6);
        vertex(x, y, whiteU, whiteV, r, g, b, a);
        vertex(x + w, y, whiteU, whiteV, r, g, b, a);
        vertex(x + w, y + h, whiteU, whiteV, r, g, b, a);
        vertex(x, y, whiteU, whiteV, r, g, b, a);
        vertex(x + w, y + h, whiteU, whiteV, r, g, b, a);
        vertex(x, y + h, whiteU, whiteV, r, g, b, a);
    }

    private void texQuad(float x, float y, float w, float h,
                         float u0, float v0, float u1, float v1,
                         float r, float g, float b, float a) {
        ensure(6);
        vertex(x, y, u0, v0, r, g, b, a);
        vertex(x + w, y, u1, v0, r, g, b, a);
        vertex(x + w, y + h, u1, v1, r, g, b, a);
        vertex(x, y, u0, v0, r, g, b, a);
        vertex(x + w, y + h, u1, v1, r, g, b, a);
        vertex(x, y + h, u0, v1, r, g, b, a);
    }

    public void quad(float x, float y, float w, float h, float r, float g, float b, float a) {
        solidQuad(x, y, w, h, r, g, b, a);
    }

    /** Filled triangle, used for ornaments, emblems and small icons. */
    public void triangle(float x1, float y1, float x2, float y2, float x3, float y3,
                         float r, float g, float b, float a) {
        solidTri(x1, y1, x2, y2, x3, y3, r, g, b, a);
    }

    private void gradientQuad(float x, float y, float w, float h,
                              float rt, float gt, float bt, float at,
                              float rb, float gb, float bb, float ab) {
        ensure(6);
        vertex(x, y, whiteU, whiteV, rt, gt, bt, at);
        vertex(x + w, y, whiteU, whiteV, rt, gt, bt, at);
        vertex(x + w, y + h, whiteU, whiteV, rb, gb, bb, ab);
        vertex(x, y, whiteU, whiteV, rt, gt, bt, at);
        vertex(x + w, y + h, whiteU, whiteV, rb, gb, bb, ab);
        vertex(x, y + h, whiteU, whiteV, rb, gb, bb, ab);
    }

    private static float lerp(float a, float b, float t) {
        return a + (b - a) * t;
    }

    /** Rounded rectangle with a smooth vertical gradient from the top colour to the bottom colour. */
    public void roundedRectGradient(float x, float y, float w, float h, float radius,
                                    float rt, float gt, float bt, float at,
                                    float rb, float gb, float bb, float ab) {
        if (w <= 0f || h <= 0f) return;
        float rad = Math.min(radius, Math.min(w, h) * 0.5f);
        if (rad <= 0.5f) {
            gradientQuad(x, y, w, h, rt, gt, bt, at, rb, gb, bb, ab);
            return;
        }
        gradientQuad(x + rad, y, w - rad * 2f, h, rt, gt, bt, at, rb, gb, bb, ab);
        float tA = rad / h;
        float tB = (h - rad) / h;
        float rA = lerp(rt, rb, tA), gA = lerp(gt, gb, tA), bA = lerp(bt, bb, tA), aA = lerp(at, ab, tA);
        float rB = lerp(rt, rb, tB), gB = lerp(gt, gb, tB), bB = lerp(bt, bb, tB), aB = lerp(at, ab, tB);
        gradientQuad(x, y + rad, rad, h - rad * 2f, rA, gA, bA, aA, rB, gB, bB, aB);
        gradientQuad(x + w - rad, y + rad, rad, h - rad * 2f, rA, gA, bA, aA, rB, gB, bB, aB);
        arcCorner(x + rad, y + rad, rad, 180f, 270f, rt, gt, bt, at);
        arcCorner(x + w - rad, y + rad, rad, 270f, 360f, rt, gt, bt, at);
        arcCorner(x + w - rad, y + h - rad, rad, 0f, 90f, rb, gb, bb, ab);
        arcCorner(x + rad, y + h - rad, rad, 90f, 180f, rb, gb, bb, ab);
    }

    public void roundedRect(float x, float y, float w, float h, float radius, float r, float g, float b, float a) {
        if (w <= 0f || h <= 0f) return;
        float rad = Math.min(radius, Math.min(w, h) * 0.5f);
        if (rad <= 0.5f) {
            solidQuad(x, y, w, h, r, g, b, a);
            return;
        }
        // Horizontal band, then the two side strips, then four quarter-circle corners.
        solidQuad(x + rad, y, w - rad * 2f, h, r, g, b, a);
        solidQuad(x, y + rad, rad, h - rad * 2f, r, g, b, a);
        solidQuad(x + w - rad, y + rad, rad, h - rad * 2f, r, g, b, a);
        arcCorner(x + rad, y + rad, rad, 180f, 270f, r, g, b, a);
        arcCorner(x + w - rad, y + rad, rad, 270f, 360f, r, g, b, a);
        arcCorner(x + w - rad, y + h - rad, rad, 0f, 90f, r, g, b, a);
        arcCorner(x + rad, y + h - rad, rad, 90f, 180f, r, g, b, a);
    }

    private void arcCorner(float cx, float cy, float rad, float a0, float a1, float r, float g, float b, float a) {
        int seg = 5;
        float px = cx + rad * (float) Math.cos(Math.toRadians(a0));
        float py = cy + rad * (float) Math.sin(Math.toRadians(a0));
        for (int i = 1; i <= seg; i++) {
            float ang = (float) Math.toRadians(a0 + (a1 - a0) * i / seg);
            float nx = cx + rad * (float) Math.cos(ang);
            float ny = cy + rad * (float) Math.sin(ang);
            solidTri(cx, cy, px, py, nx, ny, r, g, b, a);
            px = nx;
            py = ny;
        }
    }

    /** Draws text with its cell top at y. Returns the advance width. */
    public float text(int font, String s, float x, float y, float r, float g, float b, float a) {
        if (s == null || s.isEmpty()) return 0f;
        FontInfo info = fonts[font];
        float pen = x;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < FIRST_CHAR || c > LAST_CHAR) c = '?';
            Glyph gl = info.glyphs[c - FIRST_CHAR];
            if (gl.advance > 0f) {
                texQuad(pen, y, gl.pw / scale, gl.ph / scale, gl.u0, gl.v0, gl.u1, gl.v1, r, g, b, a);
            }
            pen += gl.advance;
        }
        return pen - x;
    }
}
