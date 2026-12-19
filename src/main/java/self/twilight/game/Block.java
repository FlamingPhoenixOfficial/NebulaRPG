package self.twilight.game;

public enum Block {
    AIR(0, -1, -1, -1),
    GRASS(1, 0, 1, 2),
    DIRT(2, 2, 2, 2),
    STONE(3, 3, 3, 3),
    WOOD(4, 5, 4, 5),
    LEAVES(5, 6, 6, 6);

    public final int id;
    public final int topTile;
    public final int sideTile;
    public final int bottomTile;

    Block(int id, int topTile, int sideTile, int bottomTile) {
        this.id = id;
        this.topTile = topTile;
        this.sideTile = sideTile;
        this.bottomTile = bottomTile;
    }

    public static Block byId(int id) {
        for (Block b : values()) {
            if (b.id == id) return b;
        }
        return AIR;
    }

    public boolean isSolid() {
        return this != AIR;
    }
}
