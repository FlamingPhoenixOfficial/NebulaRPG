package self.twilight.game;

import static org.lwjgl.opengl.GL15.*;
import static org.lwjgl.opengl.GL20.*;
import static org.lwjgl.opengl.GL30.*;

public class ChunkMesh {
    private static final float EPS = 0.001f;
    private static final int STRIDE = 6; // x, y, z, u, v, shade

    private final int vao;
    private final int vbo;
    private int vertexCount;

    public ChunkMesh() {
        vao = glGenVertexArrays();
        vbo = glGenBuffers();
        glBindVertexArray(vao);
        glBindBuffer(GL_ARRAY_BUFFER, vbo);
        int strideBytes = STRIDE * Float.BYTES;
        glVertexAttribPointer(0, 3, GL_FLOAT, false, strideBytes, 0L);
        glEnableVertexAttribArray(0);
        glVertexAttribPointer(1, 2, GL_FLOAT, false, strideBytes, 3L * Float.BYTES);
        glEnableVertexAttribArray(1);
        glVertexAttribPointer(2, 1, GL_FLOAT, false, strideBytes, 5L * Float.BYTES);
        glEnableVertexAttribArray(2);
        glBindVertexArray(0);
    }

    public void rebuild(World world, int chunkX, int chunkZ) {
        int sizeEstimate = World.CHUNK * World.CHUNK * 24 * STRIDE;
        float[] data = new float[sizeEstimate];
        int n = 0;
        int x0 = chunkX * World.CHUNK;
        int z0 = chunkZ * World.CHUNK;

        for (int y = 0; y < World.SIZE_Y; y++) {
            for (int z = z0; z < z0 + World.CHUNK; z++) {
                for (int x = x0; x < x0 + World.CHUNK; x++) {
                    Block block = world.getBlock(x, y, z);
                    if (!block.isSolid()) continue;

                    // +Y top
                    if (!world.getBlock(x, y + 1, z).isSolid()) {
                        n = face(data, n, block.topTile, 1.0f,
                                x, y + 1, z + 1, x + 1, y + 1, z + 1, x + 1, y + 1, z, x, y + 1, z);
                    }
                    // -Y bottom
                    if (!world.getBlock(x, y - 1, z).isSolid()) {
                        n = face(data, n, block.bottomTile, 0.5f,
                                x, y, z, x + 1, y, z, x + 1, y, z + 1, x, y, z + 1);
                    }
                    // +X east
                    if (!world.getBlock(x + 1, y, z).isSolid()) {
                        n = face(data, n, block.sideTile, 0.65f,
                                x + 1, y, z + 1, x + 1, y, z, x + 1, y + 1, z, x + 1, y + 1, z + 1);
                    }
                    // -X west
                    if (!world.getBlock(x - 1, y, z).isSolid()) {
                        n = face(data, n, block.sideTile, 0.65f,
                                x, y, z, x, y, z + 1, x, y + 1, z + 1, x, y + 1, z);
                    }
                    // +Z south
                    if (!world.getBlock(x, y, z + 1).isSolid()) {
                        n = face(data, n, block.sideTile, 0.8f,
                                x, y, z + 1, x + 1, y, z + 1, x + 1, y + 1, z + 1, x, y + 1, z + 1);
                    }
                    // -Z north
                    if (!world.getBlock(x, y, z - 1).isSolid()) {
                        n = face(data, n, block.sideTile, 0.8f,
                                x + 1, y, z, x, y, z, x, y + 1, z, x + 1, y + 1, z);
                    }
                }
            }
        }

        vertexCount = n / STRIDE;
        glBindBuffer(GL_ARRAY_BUFFER, vbo);
        glBufferData(GL_ARRAY_BUFFER, java.util.Arrays.copyOf(data, n), GL_STATIC_DRAW);
    }

    private static float[] tileUV = new float[4];

    private static float[] uv(int tile, float[] out) {
        int col = tile % TextureAtlas.TILES;
        int row = tile / TextureAtlas.TILES;
        float u0 = col / (float) TextureAtlas.TILES + EPS;
        float u1 = (col + 1) / (float) TextureAtlas.TILES - EPS;
        // Image row 0 is at the top, texture v = 0 is at the bottom.
        float vTop = 1.0f - row / (float) TextureAtlas.TILES - EPS;
        float vBottom = 1.0f - (row + 1) / (float) TextureAtlas.TILES + EPS;
        out[0] = u0;
        out[1] = vBottom;
        out[2] = u1;
        out[3] = vTop;
        return out;
    }

    private static int face(float[] data, int n, int tile, float shade,
                            float x0, float y0, float z0, float x1, float y1, float z1,
                            float x2, float y2, float z2, float x3, float y3, float z3) {
        float[] t = uv(tile, tileUV);
        // v0 bottom-left, v1 bottom-right, v2 top-right, v3 top-left
        n = vert(data, n, x0, y0, z0, t[0], t[1], shade);
        n = vert(data, n, x1, y1, z1, t[2], t[1], shade);
        n = vert(data, n, x2, y2, z2, t[2], t[3], shade);

        n = vert(data, n, x0, y0, z0, t[0], t[1], shade);
        n = vert(data, n, x2, y2, z2, t[2], t[3], shade);
        n = vert(data, n, x3, y3, z3, t[0], t[3], shade);
        return n;
    }

    private static int vert(float[] data, int n, float x, float y, float z, float u, float v, float shade) {
        data[n++] = x;
        data[n++] = y;
        data[n++] = z;
        data[n++] = u;
        data[n++] = v;
        data[n++] = shade;
        return n;
    }

    public void draw() {
        if (vertexCount == 0) return;
        glBindVertexArray(vao);
        glDrawArrays(GL_TRIANGLES, 0, vertexCount);
    }
}
