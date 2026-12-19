package self.twilight.game;

import org.lwjgl.BufferUtils;

import java.awt.image.BufferedImage;
import java.nio.ByteBuffer;
import java.util.Random;

import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL12.GL_CLAMP_TO_EDGE;

public class TextureAtlas {
    public static final int TILES = 4;
    public static final int TILE_PX = 16;
    public static final int SIZE = TILES * TILE_PX;

    private final int textureId;

    public TextureAtlas() {
        BufferedImage img = new BufferedImage(SIZE, SIZE, BufferedImage.TYPE_INT_ARGB);
        Random rnd = new Random(42);

        noiseTile(img, 0, rnd, 0x5FA83A, 18);        // grass top
        grassSideTile(img, 1, rnd);                   // grass side
        noiseTile(img, 2, rnd, 0x866043, 14);         // dirt
        noiseTile(img, 3, rnd, 0x8A8A8A, 16);         // stone
        logSideTile(img, 4, rnd);                     // log side
        logTopTile(img, 5, rnd);                      // log top
        leavesTile(img, 6, rnd);                      // leaves

        ByteBuffer pixels = BufferUtils.createByteBuffer(SIZE * SIZE * 4);
        for (int y = 0; y < SIZE; y++) {
            for (int x = 0; x < SIZE; x++) {
                int argb = img.getRGB(x, y);
                pixels.put((byte) ((argb >> 16) & 0xFF));
                pixels.put((byte) ((argb >> 8) & 0xFF));
                pixels.put((byte) (argb & 0xFF));
                pixels.put((byte) ((argb >>> 24) & 0xFF));
            }
        }
        pixels.flip();

        textureId = glGenTextures();
        glBindTexture(GL_TEXTURE_2D, textureId);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
        glTexImage2D(GL_TEXTURE_2D, 0, org.lwjgl.opengl.GL11.GL_RGBA8, SIZE, SIZE, 0, GL_RGBA, GL_UNSIGNED_BYTE, pixels);
    }

    public int id() {
        return textureId;
    }

    private static int vary(int rgb, Random rnd, int amount) {
        int r = clamp(((rgb >> 16) & 0xFF) + rnd.nextInt(amount * 2 + 1) - amount);
        int g = clamp(((rgb >> 8) & 0xFF) + rnd.nextInt(amount * 2 + 1) - amount);
        int b = clamp((rgb & 0xFF) + rnd.nextInt(amount * 2 + 1) - amount);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    private static int clamp(int v) {
        return Math.max(0, Math.min(255, v));
    }

    private static void set(BufferedImage img, int tile, int tx, int ty, int argb) {
        int col = tile % TILES;
        int row = tile / TILES;
        img.setRGB(col * TILE_PX + tx, row * TILE_PX + ty, argb);
    }

    private static void noiseTile(BufferedImage img, int tile, Random rnd, int base, int amount) {
        for (int y = 0; y < TILE_PX; y++) {
            for (int x = 0; x < TILE_PX; x++) {
                set(img, tile, x, y, vary(base, rnd, amount));
            }
        }
    }

    private static void grassSideTile(BufferedImage img, int tile, Random rnd) {
        for (int y = 0; y < TILE_PX; y++) {
            for (int x = 0; x < TILE_PX; x++) {
                int greenDepth = 3 + (rnd.nextInt(3) == 0 ? 1 : 0);
                int color = y < greenDepth ? vary(0x5FA83A, rnd, 16) : vary(0x866043, rnd, 14);
                set(img, tile, x, y, color);
            }
        }
    }

    private static void logSideTile(BufferedImage img, int tile, Random rnd) {
        for (int x = 0; x < TILE_PX; x++) {
            int stripe = ((x % 4) == 1 || (x % 4) == 2) ? -22 : 10;
            for (int y = 0; y < TILE_PX; y++) {
                int base = 0x6B4F2A;
                int r = clamp(((base >> 16) & 0xFF) + stripe + rnd.nextInt(9) - 4);
                int g = clamp(((base >> 8) & 0xFF) + stripe + rnd.nextInt(9) - 4);
                int b = clamp((base & 0xFF) + stripe + rnd.nextInt(9) - 4);
                set(img, tile, x, y, 0xFF000000 | (r << 16) | (g << 8) | b);
            }
        }
    }

    private static void logTopTile(BufferedImage img, int tile, Random rnd) {
        for (int y = 0; y < TILE_PX; y++) {
            for (int x = 0; x < TILE_PX; x++) {
                double dx = x - 7.5, dy = y - 7.5;
                int ring = (int) (Math.sqrt(dx * dx + dy * dy) / 2.0);
                int base = (ring % 2 == 0) ? 0x9A7748 : 0x6B4F2A;
                set(img, tile, x, y, vary(base, rnd, 8));
            }
        }
    }

    private static void leavesTile(BufferedImage img, int tile, Random rnd) {
        for (int y = 0; y < TILE_PX; y++) {
            for (int x = 0; x < TILE_PX; x++) {
                int base = rnd.nextInt(5) == 0 ? 0x2A5A20 : 0x3E7A2E;
                set(img, tile, x, y, vary(base, rnd, 20));
            }
        }
    }
}
