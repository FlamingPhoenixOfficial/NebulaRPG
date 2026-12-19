package self.twilight.game;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/**
 * Collects real performance data for the F3 debug screen:
 * FPS from the game loop, CPU load and RAM from the OS MXBean, and GPU name and
 * utilization from Windows performance counters (PowerShell helper processes).
 */
public class PerformanceMonitor {
    private static final double NANOS_PER_SECOND = 1_000_000_000.0;
    private static final int FRAME_WINDOW = 120;

    private static final String GPU_SCRIPT = """
            $ErrorActionPreference = 'SilentlyContinue'
            $bs = [char]92
            $path = $bs + 'GPU Engine(*)' + $bs + 'Utilization Percentage'
            while ($true) {
                $v = 'NA'
                try {
                    $samples = (Get-Counter $path -ErrorAction Stop).CounterSamples
                    $groups = @{}
                    foreach ($s in $samples) {
                        if ($s.InstanceName -match 'engtype_(.+)$') {
                            $t = $Matches[1]
                            $groups[$t] = [double]$groups[$t] + [double]$s.CookedValue
                        }
                    }
                    $max = 0.0
                    foreach ($g in $groups.Values) { if ($g -gt $max) { $max = $g } }
                    if ($max -gt 100.0) { $max = 100.0 }
                    if ($max -lt 0.0) { $max = 0.0 }
                    $v = $max.ToString('0.0', [System.Globalization.CultureInfo]::InvariantCulture)
                } catch { $v = 'NA' }
                [Console]::Out.WriteLine('GPU=' + $v)
                [Console]::Out.Flush()
                Start-Sleep -Milliseconds 200
            }
            """;
    private static final String NAME_SCRIPT = """
            $ErrorActionPreference = 'SilentlyContinue'
            $cpu = (Get-CimInstance Win32_Processor | Select-Object -First 1).Name
            if ($cpu) { Write-Output ('CPU=' + $cpu.Trim()) }
            $gpu = (Get-CimInstance Win32_VideoController | Where-Object { $_.Name -notlike 'Microsoft Basic*' } | Select-Object -First 1).Name
            if ($gpu) { Write-Output ('GPU=' + $gpu.Trim()) }
            """;

    private final long[] frameIntervals = new long[FRAME_WINDOW];
    private int frameIndex;
    private int frameCount;
    private long lastFrameNanos;
    private volatile double fps;
    private volatile double frameMs;

    private volatile double cpuLoad = -1;       // 0..1 system-wide, -1 unavailable
    private volatile long ramTotal = -1;
    private volatile long ramFree = -1;
    private volatile long jvmUsed = -1;
    private volatile String cpuName;
    private volatile String gpuName;
    private volatile double gpuLoad = -1;       // percent, -1 unavailable

    private volatile boolean running;
    private volatile Process gpuProcess;
    private volatile Process nameProcess;

    public void start() {
        if (running) return;
        running = true;
        startDaemon(this::sampleSystem, "perf-cpu-ram");
        if (isWindows()) {
            startDaemon(this::sampleGpu, "perf-gpu");
            startDaemon(this::queryNames, "perf-names");
        }
    }

    private static void startDaemon(Runnable r, String name) {
        Thread t = new Thread(r, name);
        t.setDaemon(true);
        t.start();
    }

    private static boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
    }

    public void close() {
        running = false;
        destroy(gpuProcess);
        destroy(nameProcess);
    }

    private static void destroy(Process p) {
        if (p == null) return;
        try {
            p.destroy();
            if (!p.waitFor(300, TimeUnit.MILLISECONDS)) p.destroyForcibly();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            p.destroyForcibly();
        }
    }

    /** Call once per rendered frame. Computes FPS as the average over the last 60 frames. */
    public void onFrame() {
        long now = System.nanoTime();
        if (lastFrameNanos != 0) {
            long delta = now - lastFrameNanos;
            frameIntervals[frameIndex] = delta;
            frameIndex = (frameIndex + 1) % FRAME_WINDOW;
            if (frameCount < FRAME_WINDOW) frameCount++;
            int n = Math.min(frameCount, 60);
            long sum = 0;
            for (int i = 1; i <= n; i++) {
                sum += frameIntervals[(frameIndex - i + FRAME_WINDOW) % FRAME_WINDOW];
            }
            double avg = sum / (double) n;
            frameMs = avg / 1_000_000.0;
            fps = NANOS_PER_SECOND / avg;
        }
        lastFrameNanos = now;
    }

    private void sampleSystem() {
        java.lang.management.OperatingSystemMXBean raw = ManagementFactory.getOperatingSystemMXBean();
        com.sun.management.OperatingSystemMXBean os =
                raw instanceof com.sun.management.OperatingSystemMXBean m ? m : null;
        while (running) {
            try {
                if (os != null) {
                    double load = os.getCpuLoad();
                    if (load >= 0) cpuLoad = load;
                    long total = os.getTotalMemorySize();
                    long free = os.getFreeMemorySize();
                    if (total > 0) {
                        ramTotal = total;
                        ramFree = free;
                    }
                }
                Runtime rt = Runtime.getRuntime();
                jvmUsed = rt.totalMemory() - rt.freeMemory();
            } catch (Throwable ignored) {
                // Keep last known values.
            }
            if (!sleep(500)) break;
        }
    }

    private void sampleGpu() {
        try {
            Process p = startPowershell(GPU_SCRIPT);
            gpuProcess = p;
            if (!running) {
                destroy(p);
                return;
            }
            try (BufferedReader in = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while (running && (line = in.readLine()) != null) {
                    line = line.trim();
                    if (line.startsWith("GPU=")) {
                        String v = line.substring(4);
                        if (v.equalsIgnoreCase("NA")) {
                            gpuLoad = -1;
                        } else {
                            try {
                                gpuLoad = Double.parseDouble(v);
                            } catch (NumberFormatException ignored) {
                                gpuLoad = -1;
                            }
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
            gpuLoad = -1;
        }
    }

    private void queryNames() {
        try {
            Process p = startPowershell(NAME_SCRIPT);
            nameProcess = p;
            if (!running) {
                destroy(p);
                return;
            }
            try (BufferedReader in = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while (running && (line = in.readLine()) != null) {
                    line = line.trim();
                    if (line.startsWith("CPU=")) {
                        String v = line.substring(4).trim();
                        if (!v.isEmpty()) cpuName = v;
                    } else if (line.startsWith("GPU=")) {
                        String v = line.substring(4).trim();
                        if (!v.isEmpty()) gpuName = v;
                    }
                }
            }
        } catch (Throwable ignored) {
            // Names stay unknown.
        }
    }

    private static Process startPowershell(String script) throws IOException {
        // -EncodedCommand avoids Windows command-line escaping issues with the multi-line script.
        String encoded = java.util.Base64.getEncoder().encodeToString(script.getBytes(StandardCharsets.UTF_16LE));
        ProcessBuilder pb = new ProcessBuilder(
                "powershell.exe", "-NoProfile", "-NonInteractive", "-ExecutionPolicy", "Bypass", "-EncodedCommand", encoded);
        pb.redirectErrorStream(true);
        return pb.start();
    }

    private boolean sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            return false;
        }
        return running;
    }

    public double getFps() {
        return fps;
    }

    public double getFrameMs() {
        return frameMs;
    }

    /** System-wide CPU load in percent, or -1 when unavailable. */
    public double getCpuLoadPercent() {
        return cpuLoad < 0 ? -1 : cpuLoad * 100.0;
    }

    public String getCpuName() {
        String name = cpuName;
        if (name == null) {
            String env = System.getenv("PROCESSOR_IDENTIFIER");
            if (env != null && !env.isBlank()) name = env.trim();
        }
        return name;
    }

    public String getGpuName() {
        return gpuName;
    }

    /** GPU utilization in percent, or -1 when no counter is available. */
    public double getGpuLoadPercent() {
        return gpuLoad;
    }

    public long getRamTotal() {
        return ramTotal;
    }

    public long getRamUsed() {
        long total = ramTotal;
        long free = ramFree;
        if (total <= 0 || free < 0) return -1;
        return total - free;
    }

    public long getJvmUsed() {
        return jvmUsed;
    }
}
