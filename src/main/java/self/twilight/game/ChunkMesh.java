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

    private float[] data = new float[World.CHUNK * World.CHUNK * 24 * STRIDE];
    private int n;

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
        n = 0;
        int x0 = chunkX * World.CHUNK;
        int z0 = chunkZ * World.CHUNK;

        for (int y = 0; y < World.SIZE_Y; y++) {
            for (int z = z0; z < z0 + World.CHUNK; z++) {
                for (int x = x0; x < x0 + World.CHUNK; x++) {
                    Block block = world.getBlock(x, y, z);
                    if (!block.isSolid()) continue;

                    // +Y top
                    if (!world.getBlock(x, y + 1, z).isSolid()) {
                        face(block.topTile, 1.0f,
                                x, y + 1, z + 1, x + 1, y + 1, z + 1, x + 1, y + 1, z, x, y + 1, z);
                    }
                    // -Y bottom
                    if (!world.getBlock(x, y - 1, z).isSolid()) {
                        face(block.bottomTile, 0.5f,
                                x, y, z, x + 1, y, z, x + 1, y, z + 1, x, y, z + 1);
                    }
                    // +X east
                    if (!world.getBlock(x + 1, y, z).isSolid()) {
                        face(block.sideTile, 0.65f,
                                x + 1, y, z + 1, x + 1, y, z, x + 1, y + 1, z, x + 1, y + 1, z + 1);
                    }
                    // -X west
                    if (!world.getBlock(x - 1, y, z).isSolid()) {
                        face(block.sideTile, 0.65f,
                                x, y, z, x, y, z + 1, x, y + 1, z + 1, x, y + 1, z);
                    }
                    // +Z south
                    if (!world.getBlock(x, y, z + 1).isSolid()) {
                        face(block.sideTile, 0.8f,
                                x, y, z + 1, x + 1, y, z + 1, x + 1, y + 1, z + 1, x, y + 1, z + 1);
                    }
                    // -Z north
                    if (!world.getBlock(x, y, z - 1).isSolid()) {
                        face(block.sideTile, 0.8f,
                                x + 1, y, z, x, y, z, x, y + 1, z, x + 1, y + 1, z);
                    }
                }
            }
        }

        vertexCount = n / STRIDE;
        glBindBuffer(GL_ARRAY_BUFFER, vbo);
        glBufferData(GL_ARRAY_BUFFER, java.util.Arrays.copyOf(data, n), GL_STATIC_DRAW);
    }

    private static float[] tileUV(int tile) {
        int col = tile % TextureAtlas.TILES;
        int row = tile / TextureAtlas.TILES;
        float u0 = col / (float) TextureAtlas.TILES + EPS;
        float u1 = (col + 1) / (float) TextureAtlas.TILES - EPS;
        // glTexImage2D row 0 is the top image row, so texture v grows from top to bottom.
        float vTop = row / (float) TextureAtlas.TILES + EPS;
        float vBottom = (row + 1) / (float) TextureAtlas.TILES - EPS;
        return new float[]{u0, vBottom, u1, vTop};
    }

    private void face(int tile, float shade,
                      float x0, float y0, float z0, float x1, float y1, float z1,
                      float x2, float y2, float z2, float x3, float y3, float z3) {
        float[] t = tileUV(tile);
        // v0 bottom-left, v1 bottom-right, v2 top-right, v3 top-left
        vert(x0, y0, z0, t[0], t[1], shade);
        vert(x1, y1, z1, t[2], t[1], shade);
        vert(x2, y2, z2, t[2], t[3], shade);

        vert(x0, y0, z0, t[0], t[1], shade);
        vert(x2, y2, z2, t[2], t[3], shade);
        vert(x3, y3, z3, t[0], t[3], shade);
    }

    private void vert(float x, float y, float z, float u, float v, float shade) {
        if (n + STRIDE > data.length) {
            data = java.util.Arrays.copyOf(data, data.length * 2);
        }
        data[n++] = x;
        data[n++] = y;
        data[n++] = z;
        data[n++] = u;
        data[n++] = v;
        data[n++] = shade;
    }

    public void draw() {
        if (vertexCount == 0) return;
        glBindVertexArray(vao);
        glDrawArrays(GL_TRIANGLES, 0, vertexCount);
    }
}
