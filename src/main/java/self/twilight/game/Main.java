package self.twilight.game;

import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.lwjgl.BufferUtils;
import org.lwjgl.glfw.GLFWErrorCallback;
import org.lwjgl.opengl.GL;

import java.nio.ByteBuffer;

import static org.lwjgl.glfw.Callbacks.glfwFreeCallbacks;
import static org.lwjgl.glfw.GLFW.*;
import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL13.*;
import static org.lwjgl.system.MemoryUtil.NULL;

public class Main {
    private static final String VERSION = Main.class.getPackage().getImplementationVersion() == null
            ? "dev" : Main.class.getPackage().getImplementationVersion();

    private long window;
    private int width = 1280;
    private int height = 720;

    private final boolean selfTest;

    private final World world = new World();
    private final Player player = new Player();
    private final ChunkMesh[][] meshes = new ChunkMesh[World.CHUNKS_X][World.CHUNKS_Z];

    private ShaderProgram shader;
    private TextureAtlas atlas;

    private double lastMouseX;
    private double lastMouseY;
    private boolean firstMouse = true;
    private volatile boolean breakRequested = false;
    private volatile boolean placeRequested = false;

    private Main(boolean selfTest) {
        this.selfTest = selfTest;
    }

    public static void main(String[] args) {
        boolean selfTest = args.length > 0 && args[0].equals("--selftest");
        new Main(selfTest).run();
    }

    private void run() {
        GLFWErrorCallback.createPrint(System.err).set();
        if (!glfwInit()) throw new IllegalStateException("Could not start GLFW");

        glfwDefaultWindowHints();
        glfwWindowHint(GLFW_CONTEXT_VERSION_MAJOR, 3);
        glfwWindowHint(GLFW_CONTEXT_VERSION_MINOR, 3);
        glfwWindowHint(GLFW_OPENGL_PROFILE, GLFW_OPENGL_CORE_PROFILE);
        glfwWindowHint(GLFW_VISIBLE, GLFW_FALSE);
        glfwWindowHint(GLFW_RESIZABLE, GLFW_TRUE);

        window = glfwCreateWindow(width, height, "NotMineCraft " + VERSION, NULL, NULL);
        if (window == NULL) {
            glfwTerminate();
            throw new IllegalStateException("Could not create the game window");
        }

        glfwSetFramebufferSizeCallback(window, (win, w, h) -> {
            width = w;
            height = h;
        });
        glfwSetCursorPosCallback(window, (win, x, y) -> {
            if (firstMouse) {
                lastMouseX = x;
                lastMouseY = y;
                firstMouse = false;
                return;
            }
            float dx = (float) (x - lastMouseX);
            float dy = (float) (y - lastMouseY);
            lastMouseX = x;
            lastMouseY = y;
            float sensitivity = 0.12f;
            player.yaw += dx * sensitivity;
            player.pitch = Math.max(-89f, Math.min(89f, player.pitch - dy * sensitivity));
        });
        glfwSetMouseButtonCallback(window, (win, button, action, mods) -> {
            if (action != GLFW_PRESS) return;
            if (button == GLFW_MOUSE_BUTTON_LEFT) breakRequested = true;
            if (button == GLFW_MOUSE_BUTTON_RIGHT) placeRequested = true;
        });
        glfwSetKeyCallback(window, (win, key, scancode, action, mods) -> {
            if (action == GLFW_PRESS && key == GLFW_KEY_ESCAPE) {
                glfwSetWindowShouldClose(win, true);
            }
        });

        glfwMakeContextCurrent(window);
        glfwSwapInterval(selfTest ? 0 : 1);
        if (!selfTest) glfwShowWindow(window);
        GL.createCapabilities();

        atlas = new TextureAtlas();
        shader = new ShaderProgram();

        for (int cx = 0; cx < World.CHUNKS_X; cx++) {
            for (int cz = 0; cz < World.CHUNKS_Z; cz++) {
                ChunkMesh mesh = new ChunkMesh();
                mesh.rebuild(world, cx, cz);
                meshes[cx][cz] = mesh;
            }
        }

        player.respawn(world);
        if (!selfTest) glfwSetInputMode(window, GLFW_CURSOR, GLFW_CURSOR_DISABLED);

        glEnable(GL_DEPTH_TEST);
        glEnable(GL_CULL_FACE);
        glCullFace(GL_BACK);
        glClearColor(0.55f, 0.75f, 0.95f, 1.0f);

        if (selfTest) {
            runSelfTest();
            glfwFreeCallbacks(window);
            glfwDestroyWindow(window);
            glfwTerminate();
            return;
        }

        double lastTime = glfwGetTime();
        while (!glfwWindowShouldClose(window)) {
            double now = glfwGetTime();
            double dt = Math.min(now - lastTime, 0.05);
            lastTime = now;

            handleInput(dt);
            handleActions();
            render();

            glfwSwapBuffers(window);
            glfwPollEvents();
        }

        glfwFreeCallbacks(window);
        glfwDestroyWindow(window);
        glfwTerminate();
    }

    private void runSelfTest() {
        render();
        glFinish();
        ByteBuffer buf = BufferUtils.createByteBuffer(width * height * 4);
        glReadPixels(0, 0, width, height, GL_RGBA, GL_UNSIGNED_BYTE, buf);
        int worldPixels = 0;
        int blackPixels = 0;
        long sumR = 0, sumG = 0, sumB = 0;
        for (int i = 0; i < width * height; i++) {
            int r = buf.get(i * 4) & 0xFF;
            int g = buf.get(i * 4 + 1) & 0xFF;
            int b = buf.get(i * 4 + 2) & 0xFF;
            boolean isSky = Math.abs(r - 140) < 12 && Math.abs(g - 191) < 12 && Math.abs(b - 242) < 12;
            if (!isSky) {
                worldPixels++;
                sumR += r;
                sumG += g;
                sumB += b;
                if (r < 8 && g < 8 && b < 8) blackPixels++;
            }
        }
        System.out.println("SELFTEST glError=" + glGetError()
                + " size=" + width + "x" + height
                + " worldPixels=" + worldPixels
                + " blackPixels=" + blackPixels
                + " avgColor=" + (worldPixels == 0 ? 0 : sumR / worldPixels) + ","
                + (worldPixels == 0 ? 0 : sumG / worldPixels) + ","
                + (worldPixels == 0 ? 0 : sumB / worldPixels));
    }

    private void handleInput(double dt) {
        double forward = 0, strafe = 0;
        if (glfwGetKey(window, GLFW_KEY_W) == GLFW_PRESS) forward += 1;
        if (glfwGetKey(window, GLFW_KEY_S) == GLFW_PRESS) forward -= 1;
        if (glfwGetKey(window, GLFW_KEY_D) == GLFW_PRESS) strafe += 1;
        if (glfwGetKey(window, GLFW_KEY_A) == GLFW_PRESS) strafe -= 1;
        if (glfwGetKey(window, GLFW_KEY_SPACE) == GLFW_PRESS) player.jump();
        if (glfwGetKey(window, GLFW_KEY_R) == GLFW_PRESS) player.respawn(world);

        player.move(world, forward, strafe, dt);
    }

    private void handleActions() {
        if (breakRequested) {
            breakRequested = false;
            Player.Hit hit = player.raycast(world, 6.0);
            if (hit != null) {
                world.setBlock(hit.x(), hit.y(), hit.z(), Block.AIR);
                rebuildAround(hit.x(), hit.z());
            }
        }
        if (placeRequested) {
            placeRequested = false;
            Player.Hit hit = player.raycast(world, 6.0);
            if (hit != null) {
                int px = hit.x() + hit.nx();
                int py = hit.y() + hit.ny();
                int pz = hit.z() + hit.nz();
                boolean inside = px >= 0 && pz >= 0 && py >= 0
                        && px < World.SIZE_X && py < World.SIZE_Y && pz < World.SIZE_Z;
                if (inside && !world.getBlock(px, py, pz).isSolid() && !player.intersectsBlock(px, py, pz)) {
                    world.setBlock(px, py, pz, Block.STONE);
                    rebuildAround(px, pz);
                }
            }
        }
    }

    private void rebuildAround(int x, int z) {
        int cx = x / World.CHUNK;
        int cz = z / World.CHUNK;
        meshes[cx][cz].rebuild(world, cx, cz);
        if (x % World.CHUNK == 0 && cx > 0) meshes[cx - 1][cz].rebuild(world, cx - 1, cz);
        if (x % World.CHUNK == World.CHUNK - 1 && cx < World.CHUNKS_X - 1) meshes[cx + 1][cz].rebuild(world, cx + 1, cz);
        if (z % World.CHUNK == 0 && cz > 0) meshes[cx][cz - 1].rebuild(world, cx, cz - 1);
        if (z % World.CHUNK == World.CHUNK - 1 && cz < World.CHUNKS_Z - 1) meshes[cx][cz + 1].rebuild(world, cx, cz + 1);
    }

    private void render() {
        glViewport(0, 0, width, height);
        glClear(GL_COLOR_BUFFER_BIT | GL_DEPTH_BUFFER_BIT);

        Vector3f eye = player.eyePos();
        Vector3f dir = player.lookDir();
        Vector3f center = new Vector3f(eye).add(dir);

        Matrix4f view = new Matrix4f().lookAt(eye, center, new Vector3f(0, 1, 0));
        float aspect = width / (float) Math.max(1, height);
        Matrix4f proj = new Matrix4f().perspective((float) Math.toRadians(70.0), aspect, 0.05f, 300f);
        Matrix4f mvp = new Matrix4f(proj).mul(view);

        shader.bind();
        shader.setMVP(mvp);
        shader.setTexture(0);
        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D, atlas.id());

        for (int cx = 0; cx < World.CHUNKS_X; cx++) {
            for (int cz = 0; cz < World.CHUNKS_Z; cz++) {
                meshes[cx][cz].draw();
            }
        }
    }
}
