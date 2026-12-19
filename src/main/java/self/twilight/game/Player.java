package self.twilight.game;

import org.joml.Vector3d;
import org.joml.Vector3f;

public class Player {
    public static final double HALF_W = 0.3;
    public static final double HEIGHT = 1.8;
    public static final double EYE = 1.62;

    public final Vector3d pos = new Vector3d();
    public final Vector3d vel = new Vector3d();
    public float yaw = 0f;
    public float pitch = 0f;
    public boolean onGround = false;

    public Vector3f eyePos() {
        return new Vector3f((float) pos.x, (float) (pos.y + EYE), (float) pos.z);
    }

    public Vector3f lookDir() {
        double yawRad = Math.toRadians(yaw);
        double pitchRad = Math.toRadians(pitch);
        return new Vector3f(
                (float) (Math.cos(pitchRad) * Math.sin(yawRad)),
                (float) Math.sin(pitchRad),
                (float) (-Math.cos(pitchRad) * Math.cos(yawRad)));
    }

    public void move(World world, double forward, double strafe, double dt) {
        double yawRad = Math.toRadians(yaw);
        double fx = Math.sin(yawRad), fz = -Math.cos(yawRad);
        double rx = Math.cos(yawRad), rz = Math.sin(yawRad);

        double wishX = fx * forward + rx * strafe;
        double wishZ = fz * forward + rz * strafe;
        double len = Math.sqrt(wishX * wishX + wishZ * wishZ);
        if (len > 1e-6) {
            wishX /= len;
            wishZ /= len;
        }
        double speed = 4.5;
        vel.x = wishX * speed;
        vel.z = wishZ * speed;
        vel.y -= 24.0 * dt;
        if (vel.y < -50) vel.y = -50;

        moveAxis(world, vel.x * dt, 0, 0);
        moveAxis(world, 0, 0, vel.z * dt);
        moveAxis(world, 0, vel.y * dt, 0);

        if (pos.y < -20) {
            respawn(world);
        }
    }

    public void jump() {
        if (onGround) {
            vel.y = 8.2;
            onGround = false;
        }
    }

    private void moveAxis(World world, double dx, double dy, double dz) {
        pos.x += dx;
        pos.y += dy;
        pos.z += dz;
        if (collides(world)) {
            pos.x -= dx;
            pos.y -= dy;
            pos.z -= dz;
            if (dy != 0) {
                vel.y = 0;
                onGround = dy < 0;
            }
        } else if (dy < 0) {
            onGround = false;
        }
    }

    public boolean collides(World world) {
        int minX = (int) Math.floor(pos.x - HALF_W);
        int maxX = (int) Math.floor(pos.x + HALF_W);
        int minY = (int) Math.floor(pos.y);
        int maxY = (int) Math.floor(pos.y + HEIGHT);
        int minZ = (int) Math.floor(pos.z - HALF_W);
        int maxZ = (int) Math.floor(pos.z + HALF_W);
        for (int y = minY; y <= maxY; y++) {
            for (int z = minZ; z <= maxZ; z++) {
                for (int x = minX; x <= maxX; x++) {
                    if (world.getBlock(x, y, z).isSolid()) return true;
                }
            }
        }
        return false;
    }

    public void respawn(World world) {
        int cx = World.SIZE_X / 2;
        int cz = World.SIZE_Z / 2;
        pos.set(cx + 0.5, world.surfaceY(cx, cz) + 1.0, cz + 0.5);
        vel.set(0, 0, 0);
    }

    public record Hit(int x, int y, int z, int nx, int ny, int nz) {
    }

    public Hit raycast(World world, double maxDist) {
        Vector3f o = eyePos();
        Vector3f d = lookDir();
        double ox = o.x, oy = o.y, oz = o.z;
        double dx = d.x, dy = d.y, dz = d.z;

        int bx = (int) Math.floor(ox);
        int by = (int) Math.floor(oy);
        int bz = (int) Math.floor(oz);

        int stepX = dx > 0 ? 1 : -1;
        int stepY = dy > 0 ? 1 : -1;
        int stepZ = dz > 0 ? 1 : -1;
        double tDeltaX = dx == 0 ? Double.MAX_VALUE : Math.abs(1.0 / dx);
        double tDeltaY = dy == 0 ? Double.MAX_VALUE : Math.abs(1.0 / dy);
        double tDeltaZ = dz == 0 ? Double.MAX_VALUE : Math.abs(1.0 / dz);
        double tMaxX = dx == 0 ? Double.MAX_VALUE : ((dx > 0 ? (bx + 1 - ox) : (ox - bx)) * tDeltaX);
        double tMaxY = dy == 0 ? Double.MAX_VALUE : ((dy > 0 ? (by + 1 - oy) : (oy - by)) * tDeltaY);
        double tMaxZ = dz == 0 ? Double.MAX_VALUE : ((dz > 0 ? (bz + 1 - oz) : (oz - bz)) * tDeltaZ);

        int nx = 0, ny = 0, nz = 0;
        double t = 0;
        while (t <= maxDist) {
            if (world.getBlock(bx, by, bz).isSolid()) {
                return new Hit(bx, by, bz, nx, ny, nz);
            }
            if (tMaxX < tMaxY && tMaxX < tMaxZ) {
                t = tMaxX;
                tMaxX += tDeltaX;
                bx += stepX;
                nx = -stepX;
                ny = 0;
                nz = 0;
            } else if (tMaxY < tMaxZ) {
                t = tMaxY;
                tMaxY += tDeltaY;
                by += stepY;
                nx = 0;
                ny = -stepY;
                nz = 0;
            } else {
                t = tMaxZ;
                tMaxZ += tDeltaZ;
                bz += stepZ;
                nx = 0;
                ny = 0;
                nz = -stepZ;
            }
        }
        return null;
    }

    public boolean intersectsBlock(int x, int y, int z) {
        return pos.x + HALF_W > x && pos.x - HALF_W < x + 1
                && pos.y + HEIGHT > y && pos.y < y + 1
                && pos.z + HALF_W > z && pos.z - HALF_W < z + 1;
    }
}
