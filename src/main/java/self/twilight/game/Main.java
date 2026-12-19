package self.twilight.game;

import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.lwjgl.BufferUtils;
import org.lwjgl.glfw.GLFWErrorCallback;
import org.lwjgl.glfw.GLFWVidMode;
import org.lwjgl.opengl.GL;

import java.nio.ByteBuffer;
import java.util.Locale;

import static org.lwjgl.glfw.Callbacks.glfwFreeCallbacks;
import static org.lwjgl.glfw.GLFW.*;
import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL13.*;
import static org.lwjgl.system.MemoryUtil.NULL;

public class Main implements GameUi.Host {
    /** Game client version. A server with another version refuses the client. */
    public static final String VERSION = Main.class.getPackage().getImplementationVersion() == null
            ? "dev" : Main.class.getPackage().getImplementationVersion();

    private long window;
    private int width = 1280;
    private int height = 720;
    private int winWidth = 1280;
    private int winHeight = 720;

    private final boolean selfTest;

    private final World world = new World();
    private final Player player = new Player();
    private final ChunkMesh[][] meshes = new ChunkMesh[World.CHUNKS_X][World.CHUNKS_Z];

    private ShaderProgram shader;
    private TextureAtlas atlas;
    private UiRenderer uiRenderer;
    private GameUi ui;
    private GameSettings settings;
    private PerformanceMonitor stats;
    private SoundEngine sound;

    private double lastMouseX;
    private double lastMouseY;
    private boolean firstMouse = true;
    private boolean debugOverlay = false;

    private GameUi.Screen appliedScreen = null;
    private final boolean[] prevBindDown = new boolean[GameSettings.ACTION_COUNT];
    private int uiLeftPresses = 0;
    private int uiLeftReleases = 0;
    private boolean breakQueued = false;
    private boolean placeQueued = false;
    private double stepDistance = 0;

    private boolean fullscreenApplied = false;
    private int windowedX, windowedY, windowedW = 1280, windowedH = 720;

    private Main(boolean selfTest) {
        this.selfTest = selfTest;
    }

    public static void main(String[] args) {
        if (args.length > 0 && args[0].equals("--statstest")) {
            runStatsTest();
            return;
        }
        if (args.length == 3 && args[0].equals("--check-server")) {
            runServerVersionCheck(args[1], args[2]);
            return;
        }
        boolean selfTest = args.length > 0 && args[0].equals("--selftest");
        new Main(selfTest).run();
    }

    /** Connects to a server, checks its version and prints a clear message when they differ. */
    private static void runServerVersionCheck(String host, String portText) {
        int port;
        try {
            port = Integer.parseInt(portText);
        } catch (NumberFormatException e) {
            System.out.println("SERVER_CHECK_FAILED Bad port: " + portText);
            System.exit(1);
            return;
        }
        try {
            String serverVersion = ServerVersion.checkServer(host, port, VERSION, 5000);
            System.out.println("SERVER_VERSION_OK client=" + VERSION + " server=" + serverVersion);
        } catch (ServerVersion.MismatchException e) {
            System.out.println("SERVER_VERSION_MISMATCH " + e.playerMessage());
            System.exit(1);
        } catch (Exception e) {
            System.out.println("SERVER_CHECK_FAILED " + e.getMessage());
            System.exit(1);
        }
    }

    private static void runStatsTest() {
        PerformanceMonitor monitor = new PerformanceMonitor();
        monitor.start();
        try {
            Thread.sleep(5000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        long total = monitor.getRamTotal();
        long used = monitor.getRamUsed();
        double gb = 1024.0 * 1024.0 * 1024.0;
        double gpu = monitor.getGpuLoadPercent();
        System.out.println(String.format(Locale.ROOT,
                "STATSTEST cpuName=%s cpuLoad=%s gpuName=%s gpuLoad=%s ram=%s jvm=%dMB",
                monitor.getCpuName(),
                monitor.getCpuLoadPercent() < 0 ? "N/A" : String.format(Locale.ROOT, "%.1f%%", monitor.getCpuLoadPercent()),
                monitor.getGpuName(),
                gpu < 0 ? "N/A" : String.format(Locale.ROOT, "%.1f%%", gpu),
                total > 0 && used >= 0
                        ? String.format(Locale.ROOT, "%.1f/%.1fGB (%.1f%%)", used / gb, total / gb, used * 100.0 / total)
                        : "N/A",
                monitor.getJvmUsed() / (1024L * 1024L)));
        monitor.close();
    }

    // ---------------------------------------------------------------- GameUi.Host

    @Override
    public void startGame() {
        player.respawn(world);
        stepDistance = 0;
    }

    @Override
    public void quitGame() {
        glfwSetWindowShouldClose(window, true);
    }

    @Override
    public void videoChanged() {
        applyVideoSettings();
    }

    @Override
    public void uiClick() {
        if (sound != null) sound.playClick();
    }

    // ---------------------------------------------------------------- main loop

    private void run() {
        GLFWErrorCallback.createPrint(System.err).set();
        if (!glfwInit()) throw new IllegalStateException("Could not start GLFW");

        settings = new GameSettings();
        settings.load();

        glfwDefaultWindowHints();
        glfwWindowHint(GLFW_CONTEXT_VERSION_MAJOR, 3);
        glfwWindowHint(GLFW_CONTEXT_VERSION_MINOR, 3);
        glfwWindowHint(GLFW_OPENGL_PROFILE, GLFW_OPENGL_CORE_PROFILE);
        glfwWindowHint(GLFW_VISIBLE, GLFW_FALSE);
        glfwWindowHint(GLFW_RESIZABLE, GLFW_TRUE);

        window = glfwCreateWindow(width, height, "NebulaRPG " + VERSION, NULL, NULL);
        if (window == NULL) {
            glfwTerminate();
            throw new IllegalStateException("Could not create the game window");
        }

        glfwSetFramebufferSizeCallback(window, (win, w, h) -> {
            if (w > 0 && h > 0) {
                width = w;
                height = h;
            }
        });
        glfwSetWindowSizeCallback(window, (win, w, h) -> {
            if (w > 0 && h > 0) {
                winWidth = w;
                winHeight = h;
            }
        });
        glfwSetCursorPosCallback(window, (win, x, y) -> {
            if (ui == null || ui.screen() != GameUi.Screen.PLAYING) return;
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
        glfwSetKeyCallback(window, (win, key, scancode, action, mods) -> {
            if (action != GLFW_PRESS) return;
            if (ui != null) ui.handleKey(key);
        });
        glfwSetCharCallback(window, (win, codepoint) -> {
            if (ui != null) ui.handleChar(codepoint);
        });
        glfwSetMouseButtonCallback(window, (win, button, action, mods) -> {
            if (ui == null) return;
            if (action == GLFW_PRESS) {
                if (ui.handleMouseButton(button)) return;
                if (ui.screen() == GameUi.Screen.PLAYING) {
                    int code = GameSettings.mouseCode(button);
                    if (settings.keys[GameSettings.ACTION_BREAK] == code) breakQueued = true;
                    if (settings.keys[GameSettings.ACTION_PLACE] == code) placeQueued = true;
                } else if (button == GLFW_MOUSE_BUTTON_LEFT) {
                    uiLeftPresses++;
                }
            } else if (action == GLFW_RELEASE) {
                if (ui.screen() != GameUi.Screen.PLAYING && button == GLFW_MOUSE_BUTTON_LEFT) {
                    uiLeftReleases++;
                }
            }
        });

        glfwMakeContextCurrent(window);
        glfwSwapInterval(selfTest ? 0 : (settings.vsync ? 1 : 0));
        GL.createCapabilities();

        atlas = new TextureAtlas();
        shader = new ShaderProgram();
        uiRenderer = new UiRenderer();
        ui = new GameUi(settings, VERSION, this, uiRenderer);
        stats = new PerformanceMonitor();
        if (!selfTest) {
            stats.start();
            sound = new SoundEngine(settings);
        }

        for (int cx = 0; cx < World.CHUNKS_X; cx++) {
            for (int cz = 0; cz < World.CHUNKS_Z; cz++) {
                ChunkMesh mesh = new ChunkMesh();
                mesh.rebuild(world, cx, cz);
                meshes[cx][cz] = mesh;
            }
        }
        player.respawn(world);

        if (selfTest) {
            runSelfTest();
            cleanup();
            return;
        }

        // Center the window, remember its windowed bounds, then apply fullscreen if saved.
        GLFWVidMode desktop = glfwGetVideoMode(glfwGetPrimaryMonitor());
        if (desktop != null) {
            glfwSetWindowPos(window, Math.max(0, (desktop.width() - width) / 2), Math.max(0, (desktop.height() - height) / 2));
        }
        glfwShowWindow(window);
        refreshSizes();
        windowedW = winWidth;
        windowedH = winHeight;
        int[] wx = new int[1], wy = new int[1];
        glfwGetWindowPos(window, wx, wy);
        windowedX = wx[0];
        windowedY = wy[0];
        if (settings.fullscreen) applyVideoSettings();

        double lastTime = glfwGetTime();
        while (!glfwWindowShouldClose(window)) {
            glfwPollEvents();

            double now = glfwGetTime();
            double dt = Math.min(now - lastTime, 0.05);
            lastTime = now;

            applyScreenChangeIfNeeded();
            if (ui.screen() == GameUi.Screen.PLAYING) {
                updatePlaying(dt);
            }
            ui.pollConnection();

            render(now);
            glfwSwapBuffers(window);
            stats.onFrame();
        }
        cleanup();
    }

    private void cleanup() {
        if (ui != null) ui.shutdown();
        if (settings != null) settings.save();
        if (stats != null) stats.close();
        if (sound != null) sound.close();
        glfwFreeCallbacks(window);
        glfwDestroyWindow(window);
        glfwTerminate();
    }

    private void refreshSizes() {
        int[] w = new int[1], h = new int[1], fw = new int[1], fh = new int[1];
        glfwGetWindowSize(window, w, h);
        glfwGetFramebufferSize(window, fw, fh);
        if (w[0] > 0 && h[0] > 0) {
            winWidth = w[0];
            winHeight = h[0];
        }
        if (fw[0] > 0 && fh[0] > 0) {
            width = fw[0];
            height = fh[0];
        }
    }

    private void applyVideoSettings() {
        if (selfTest) return;
        if (settings.fullscreen != fullscreenApplied) {
            if (settings.fullscreen) {
                int[] x = new int[1], y = new int[1], w = new int[1], h = new int[1];
                glfwGetWindowPos(window, x, y);
                glfwGetWindowSize(window, w, h);
                if (w[0] > 0 && h[0] > 0) {
                    windowedX = x[0];
                    windowedY = y[0];
                    windowedW = w[0];
                    windowedH = h[0];
                }
                long monitor = glfwGetPrimaryMonitor();
                GLFWVidMode mode = monitor == NULL ? null : glfwGetVideoMode(monitor);
                if (mode != null) {
                    glfwSetWindowMonitor(window, monitor, 0, 0, mode.width(), mode.height(), mode.refreshRate());
                    fullscreenApplied = true;
                }
            } else {
                glfwSetWindowMonitor(window, NULL, windowedX, windowedY, windowedW, windowedH, 0);
                fullscreenApplied = false;
            }
            refreshSizes();
        }
        glfwSwapInterval(settings.vsync ? 1 : 0);
    }

    private void applyScreenChangeIfNeeded() {
        GameUi.Screen s = ui.screen();
        if (s == appliedScreen) return;
        appliedScreen = s;
        if (s == GameUi.Screen.PLAYING) {
            glfwSetInputMode(window, GLFW_CURSOR, GLFW_CURSOR_DISABLED);
            firstMouse = true;
            stepDistance = 0;
            breakQueued = false;
            placeQueued = false;
            for (int i = 0; i < GameSettings.ACTION_COUNT; i++) prevBindDown[i] = isBindDown(i);
        } else {
            glfwSetInputMode(window, GLFW_CURSOR, GLFW_CURSOR_NORMAL);
        }
    }

    // ---------------------------------------------------------------- gameplay

    private boolean isBindDown(int action) {
        int code = settings.keys[action];
        if (GameSettings.isMouse(code)) {
            return glfwGetMouseButton(window, GameSettings.mouseButton(code)) == GLFW_PRESS;
        }
        return glfwGetKey(window, code) == GLFW_PRESS;
    }

    private void updatePlaying(double dt) {
        double forward = 0, strafe = 0;
        if (isBindDown(GameSettings.ACTION_FORWARD)) forward += 1;
        if (isBindDown(GameSettings.ACTION_BACK)) forward -= 1;
        if (isBindDown(GameSettings.ACTION_RIGHT)) strafe += 1;
        if (isBindDown(GameSettings.ACTION_LEFT)) strafe -= 1;

        if (isBindDown(GameSettings.ACTION_JUMP)) player.jump();

        if (edge(GameSettings.ACTION_RESPAWN)) {
            player.respawn(world);
            stepDistance = 0;
        }
        if (GameSettings.isMouse(settings.keys[GameSettings.ACTION_BREAK])) {
            if (breakQueued) breakBlock();
        } else if (edge(GameSettings.ACTION_BREAK)) {
            breakBlock();
        }
        breakQueued = false;
        if (GameSettings.isMouse(settings.keys[GameSettings.ACTION_PLACE])) {
            if (placeQueued) placeBlock();
        } else if (edge(GameSettings.ACTION_PLACE)) {
            placeBlock();
        }
        placeQueued = false;
        if (edge(GameSettings.ACTION_DEBUG)) debugOverlay = !debugOverlay;

        for (int i = 0; i < GameSettings.ACTION_COUNT; i++) prevBindDown[i] = isBindDown(i);

        boolean wasOnGround = player.onGround;
        double fallSpeed = player.vel.y;
        double beforeX = player.pos.x;
        double beforeZ = player.pos.z;
        player.move(world, forward, strafe, dt);
        double moved = Math.hypot(player.pos.x - beforeX, player.pos.z - beforeZ);
        if (player.onGround && moved > 1e-5) {
            stepDistance += moved;
            if (stepDistance >= 1.9) {
                stepDistance = 0;
                if (sound != null) sound.playStep();
            }
        }
        if (!wasOnGround && player.onGround && fallSpeed < -4.5 && sound != null) {
            sound.playLand();
        }
    }

    /** True on the frame a binding goes from up to down. */
    private boolean edge(int action) {
        boolean down = isBindDown(action);
        boolean pressed = down && !prevBindDown[action];
        if (pressed) prevBindDown[action] = true;
        return pressed;
    }

    private void breakBlock() {
        Player.Hit hit = player.raycast(world, 6.0);
        if (hit == null) return;
        world.setBlock(hit.x(), hit.y(), hit.z(), Block.AIR);
        rebuildAround(hit.x(), hit.z());
        if (sound != null) sound.playBreak();
    }

    private void placeBlock() {
        Player.Hit hit = player.raycast(world, 6.0);
        if (hit == null) return;
        int px = hit.x() + hit.nx();
        int py = hit.y() + hit.ny();
        int pz = hit.z() + hit.nz();
        boolean inside = px >= 0 && pz >= 0 && py >= 0
                && px < World.SIZE_X && py < World.SIZE_Y && pz < World.SIZE_Z;
        if (inside && !world.getBlock(px, py, pz).isSolid() && !player.intersectsBlock(px, py, pz)) {
            world.setBlock(px, py, pz, Block.STONE);
            rebuildAround(px, pz);
            if (sound != null) sound.playPlace();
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

    // ---------------------------------------------------------------- rendering

    private void render(double now) {
        glViewport(0, 0, width, height);
        glClearColor(0.55f, 0.75f, 0.95f, 1.0f);
        glClear(GL_COLOR_BUFFER_BIT | GL_DEPTH_BUFFER_BIT);

        uiRenderer.ensureScale(height / 720f);
        float scale = uiRenderer.scale();
        float lw = width / scale;
        float lh = height / scale;

        double[] cx = new double[1], cy = new double[1];
        glfwGetCursorPos(window, cx, cy);
        float ratioX = winWidth > 0 ? width / (float) winWidth : 1f;
        float ratioY = winHeight > 0 ? height / (float) winHeight : 1f;
        float mx = (float) (cx[0] * ratioX) / scale;
        float my = (float) (cy[0] * ratioY) / scale;

        boolean menuScene = ui.screen() == GameUi.Screen.MAIN_MENU || ui.isPanorama();
        if (menuScene && uiRenderer.hasMenuBackground()) {
            glDisable(GL_DEPTH_TEST);
            glDisable(GL_CULL_FACE);
            glEnable(GL_BLEND);
            glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
            uiRenderer.drawMenuBackdrop(now, lw, lh, mx, my);
        } else {
            glEnable(GL_DEPTH_TEST);
            glEnable(GL_CULL_FACE);
            glCullFace(GL_BACK);
            drawWorld(now, menuScene);
            glDisable(GL_DEPTH_TEST);
            glDisable(GL_CULL_FACE);
            glEnable(GL_BLEND);
            glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
        }

        uiRenderer.begin(lw, lh);
        ui.setTime(now);

        if (debugOverlay && stats != null) ui.drawDebug(stats, player);
        if (ui.screen() != GameUi.Screen.PLAYING) {
            boolean leftDown = glfwGetMouseButton(window, GLFW_MOUSE_BUTTON_LEFT) == GLFW_PRESS;
            ui.draw(lw, lh, mx, my, leftDown, uiLeftPresses, uiLeftReleases, stats);
            uiLeftPresses = 0;
            uiLeftReleases = 0;
        }
        uiRenderer.flush();
    }

    private void drawWorld(double now, boolean panorama) {
        Vector3f eye;
        Matrix4f view;
        if (panorama) {
            float centerX = World.SIZE_X * 0.5f;
            float centerZ = World.SIZE_Z * 0.5f;
            double t = now * 0.07;
            float radius = 26f;
            float ex = centerX + (float) (Math.cos(t) * radius);
            float ez = centerZ + (float) (Math.sin(t) * radius);
            int ix = Math.max(0, Math.min(World.SIZE_X - 1, (int) ex));
            int iz = Math.max(0, Math.min(World.SIZE_Z - 1, (int) ez));
            int sy = world.surfaceY(ix, iz);
            int cs = world.surfaceY((int) centerX, (int) centerZ);
            eye = new Vector3f(ex, Math.max(sy + 6, cs + 5), ez);
            Vector3f target = new Vector3f(centerX, cs + 4f, centerZ);
            view = new Matrix4f().lookAt(eye, target, new Vector3f(0, 1, 0));
        } else {
            eye = player.eyePos();
            Vector3f center = new Vector3f(eye).add(player.lookDir());
            view = new Matrix4f().lookAt(eye, center, new Vector3f(0, 1, 0));
        }

        float aspect = width / (float) Math.max(1, height);
        Matrix4f proj = new Matrix4f().perspective((float) Math.toRadians(settings.fov), aspect, 0.05f, 400f);
        Matrix4f mvp = new Matrix4f(proj).mul(view);

        shader.bind();
        shader.setMVP(mvp);
        shader.setTexture(0);
        shader.setBrightness(settings.brightness / 100f);
        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D, atlas.id());

        float maxDist = settings.renderDistance * (float) World.CHUNK;
        float maxDist2 = maxDist * maxDist;
        for (int cx = 0; cx < World.CHUNKS_X; cx++) {
            for (int cz = 0; cz < World.CHUNKS_Z; cz++) {
                float x0 = cx * World.CHUNK;
                float z0 = cz * World.CHUNK;
                float nearestX = Math.max(x0, Math.min(eye.x, x0 + World.CHUNK));
                float nearestZ = Math.max(z0, Math.min(eye.z, z0 + World.CHUNK));
                float dx = eye.x - nearestX;
                float dz = eye.z - nearestZ;
                if (dx * dx + dz * dz > maxDist2) continue;
                meshes[cx][cz].draw();
            }
        }
    }

    // ---------------------------------------------------------------- self test

    private void runSelfTest() {
        ui.setScreen(GameUi.Screen.PLAYING);
        render(glfwGetTime());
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

        // Render every menu screen and the debug overlay to catch GL errors.
        int uiErrors = 0;
        StringBuilder screenInfo = new StringBuilder();
        GameUi.Screen[] screens = {
                GameUi.Screen.MAIN_MENU, GameUi.Screen.PAUSE, GameUi.Screen.OPTIONS,
                GameUi.Screen.SOUNDS, GameUi.Screen.SETTINGS, GameUi.Screen.CONTROLS,
                GameUi.Screen.SERVERS
        };
        long minBright = Long.MAX_VALUE;
        for (GameUi.Screen s : screens) {
            ui.setScreen(s);
            render(glfwGetTime());
            glFinish();
            uiErrors += glGetError();
            long bright = countBrightPixels(buf);
            minBright = Math.min(minBright, bright);
            if (screenInfo.length() > 0) screenInfo.append(',');
            screenInfo.append(s.name()).append('=').append(bright);
        }
        ui.setScreen(GameUi.Screen.PLAYING);
        debugOverlay = true;
        render(glfwGetTime());
        glFinish();
        uiErrors += glGetError();
        long debugBright = countBrightPixels(buf);
        debugOverlay = false;
        System.out.println("SELFTEST_UI glErrors=" + uiErrors
                + " minMenuBrightPixels=" + minBright
                + " debugBrightPixels=" + debugBright
                + " screens=" + screenInfo);
    }

    private long countBrightPixels(ByteBuffer buf) {
        glReadPixels(0, 0, width, height, GL_RGBA, GL_UNSIGNED_BYTE, buf);
        long count = 0;
        for (int i = 0; i < width * height; i++) {
            int r = buf.get(i * 4) & 0xFF;
            int g = buf.get(i * 4 + 1) & 0xFF;
            int b = buf.get(i * 4 + 2) & 0xFF;
            if (r + g + b > 690) count++;
        }
        return count;
    }
}
