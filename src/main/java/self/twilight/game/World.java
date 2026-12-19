package self.twilight.game;

public class World {
    public static final int CHUNK = 16;
    public static final int CHUNKS_X = 4;
    public static final int CHUNKS_Z = 4;
    public static final int SIZE_X = CHUNK * CHUNKS_X;
    public static final int SIZE_Y = 48;
    public static final int SIZE_Z = CHUNK * CHUNKS_Z;

    private final byte[] blocks = new byte[SIZE_X * SIZE_Y * SIZE_Z];

    public World() {
        generate();
    }

    private int index(int x, int y, int z) {
        return (y * SIZE_Z + z) * SIZE_X + x;
    }

    public Block getBlock(int x, int y, int z) {
        if (y < 0) return Block.STONE;
        if (x < 0 || z < 0 || x >= SIZE_X || z >= SIZE_Z || y >= SIZE_Y) return Block.AIR;
        return Block.byId(blocks[index(x, y, z)]);
    }

    public void setBlock(int x, int y, int z, Block block) {
        if (x < 0 || z < 0 || y < 0 || x >= SIZE_X || y >= SIZE_Y || z >= SIZE_Z) return;
        blocks[index(x, y, z)] = (byte) block.id;
    }

    public int surfaceY(int x, int z) {
        for (int y = SIZE_Y - 1; y >= 0; y--) {
            if (getBlock(x, y, z).isSolid()) return y;
        }
        return 0;
    }

    private static double hash(int x, int z, int seed) {
        int h = x * 374761393 + z * 668265263 + seed * 1442695041;
        h = (h ^ (h >>> 13)) * 1274126177;
        h = h ^ (h >>> 16);
        return (h & 0x7fffffff) / (double) 0x7fffffff;
    }

    private static int terrainHeight(int x, int z) {
        double h = 14
                + 4.0 * Math.sin(x * 0.13) * Math.cos(z * 0.11)
                + 2.5 * Math.sin((x + z) * 0.21)
                + 1.5 * Math.cos(x * 0.31 - z * 0.27);
        return (int) Math.round(h);
    }

    private void generate() {
        for (int x = 0; x < SIZE_X; x++) {
            for (int z = 0; z < SIZE_Z; z++) {
                int h = terrainHeight(x, z);
                for (int y = 0; y < h; y++) {
                    Block b;
                    if (y < h - 4) b = Block.STONE;
                    else if (y < h - 1) b = Block.DIRT;
                    else b = Block.GRASS;
                    setBlock(x, y, z, b);
                }

                // Sparse trees, kept away from the world edge.
                boolean nearTree = false;
                for (int dx = -2; dx <= 2 && !nearTree; dx++) {
                    for (int dz = -2; dz <= 2 && !nearTree; dz++) {
                        if (hash(x + dx, z + dz, 7) > 0.992) nearTree = true;
                    }
                }
                if (!nearTree && hash(x, z, 7) > 0.992
                        && x > 2 && z > 2 && x < SIZE_X - 3 && z < SIZE_Z - 3) {
                    int trunk = 4 + (int) (hash(x, z, 11) * 2);
                    for (int y = 1; y <= trunk; y++) setBlock(x, h + y, z, Block.WOOD);
                    int top = h + trunk;
                    for (int dx = -2; dx <= 2; dx++) {
                        for (int dz = -2; dz <= 2; dz++) {
                            for (int dy = -1; dy <= 2; dy++) {
                                if (dx * dx + dz * dz + dy * dy > 5) continue;
                                if (dx == 0 && dz == 0 && dy <= 0) continue;
                                int tx = x + dx, ty = top + dy, tz = z + dz;
                                if (getBlock(tx, ty, tz) == Block.AIR) setBlock(tx, ty, tz, Block.LEAVES);
                            }
                        }
                    }
                }
            }
        }
    }
}
