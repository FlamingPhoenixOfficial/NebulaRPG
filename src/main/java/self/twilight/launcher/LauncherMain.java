package self.twilight.launcher;

import javax.swing.*;
import java.awt.*;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

public class LauncherMain {
    private static final String VERSION = "0.0.1";
    private static final String DEFAULT_REPO = "FlamingPhoenixOfficial/NotMineCraft";

    private static final Path BASE = Path.of(System.getProperty("user.home"), ".notminecraft");
    private static final Path CONFIG = BASE.resolve("launcher.properties");
    private static final Path VERSIONS = BASE.resolve("versions");

    private final HttpClient http = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    private JFrame frame;
    private JLabel installedLabel;
    private JLabel latestLabel;
    private JLabel statusLabel;
    private JPasswordField tokenField;
    private JButton playButton;
    private JButton checkButton;

    private String latestTag = null;
    private String latestDownloadUrl = null;

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> new LauncherMain().show());
    }

    private void show() {
        try {
            Files.createDirectories(VERSIONS);
        } catch (IOException e) {
            // The UI reports download errors later.
        }

        frame = new JFrame("NotMineCraft Launcher " + VERSION);
        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        frame.setSize(520, 300);
        frame.setLocationRelativeTo(null);

        JPanel panel = new JPanel(new BorderLayout(10, 10));
        panel.setBorder(BorderFactory.createEmptyBorder(16, 16, 16, 16));

        JPanel info = new JPanel(new GridLayout(0, 1, 4, 4));
        installedLabel = new JLabel();
        latestLabel = new JLabel("Latest release: not checked");
        statusLabel = new JLabel("Ready");
        info.add(installedLabel);
        info.add(latestLabel);
        info.add(statusLabel);

        JPanel tokenPanel = new JPanel(new BorderLayout(6, 0));
        tokenPanel.add(new JLabel("GitHub token:"), BorderLayout.WEST);
        tokenField = new JPasswordField();
        tokenField.setText(loadConfig().getProperty("token", ""));
        JButton saveButton = new JButton("Save");
        saveButton.addActionListener(e -> saveToken());
        tokenPanel.add(tokenField, BorderLayout.CENTER);
        tokenPanel.add(saveButton, BorderLayout.EAST);

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        checkButton = new JButton("Check for updates");
        playButton = new JButton("Play");
        checkButton.addActionListener(e -> checkForUpdates());
        playButton.addActionListener(e -> {
            if (latestTag != null) {
                downloadAndPlay();
            } else {
                playInstalled();
            }
        });
        buttons.add(checkButton);
        buttons.add(playButton);

        panel.add(info, BorderLayout.NORTH);
        panel.add(tokenPanel, BorderLayout.CENTER);
        panel.add(buttons, BorderLayout.SOUTH);

        frame.setContentPane(panel);
        refreshLabels();
        frame.setVisible(true);
    }

    private void saveToken() {
        Properties props = loadConfig();
        props.setProperty("token", new String(tokenField.getPassword()).trim());
        props.setProperty("repo", props.getProperty("repo", DEFAULT_REPO));
        try {
            Files.createDirectories(BASE);
            try (var out = Files.newOutputStream(CONFIG)) {
                props.store(out, "NotMineCraft launcher settings");
            }
            setStatus("Token saved");
        } catch (IOException e) {
            setStatus("Could not save token: " + e.getMessage());
        }
    }

    private Properties loadConfig() {
        Properties props = new Properties();
        if (Files.exists(CONFIG)) {
            try (var in = Files.newInputStream(CONFIG)) {
                props.load(in);
            } catch (IOException e) {
                // Use defaults.
            }
        }
        if (!props.containsKey("repo")) props.setProperty("repo", DEFAULT_REPO);
        return props;
    }

    private String repo() {
        return loadConfig().getProperty("repo", DEFAULT_REPO);
    }

    private String token() {
        return loadConfig().getProperty("token", "").trim();
    }

    private void refreshLabels() {
        String installed = latestInstalled();
        installedLabel.setText("Installed version: " + (installed == null ? "none" : installed));
        playButton.setText(installed == null && latestTag == null ? "Play (nothing installed)" : "Play");
    }

    private void setStatus(String text) {
        SwingUtilities.invokeLater(() -> statusLabel.setText(text));
    }

    private void checkForUpdates() {
        if (token().isEmpty()) {
            setStatus("Set a GitHub token first");
            return;
        }
        checkButton.setEnabled(false);
        setStatus("Checking GitHub releases...");
        new Thread(() -> {
            try {
                Release release = fetchLatestRelease();
                latestTag = release.tag;
                latestDownloadUrl = release.downloadUrl;
                SwingUtilities.invokeLater(() -> {
                    latestLabel.setText("Latest release: " + latestTag);
                    String installed = latestInstalled();
                    if (latestTag.equals(installed)) {
                        setStatus("You have the latest version");
                        latestTag = null;
                    } else {
                        setStatus("Update available: " + latestTag + " (press Play to download)");
                    }
                    refreshLabels();
                });
            } catch (Exception e) {
                SwingUtilities.invokeLater(() -> {
                    latestLabel.setText("Latest release: check failed");
                    setStatus("Check failed: " + e.getMessage());
                });
            } finally {
                SwingUtilities.invokeLater(() -> checkButton.setEnabled(true));
            }
        }, "release-check").start();
    }

    private void downloadAndPlay() {
        String tag = latestTag;
        String url = latestDownloadUrl;
        if (tag == null || url == null) return;
        checkButton.setEnabled(false);
        playButton.setEnabled(false);
        setStatus("Downloading " + tag + "...");
        new Thread(() -> {
            try {
                Path dir = VERSIONS.resolve(tag);
                Files.createDirectories(dir);
                Path jar = dir.resolve("NotMineCraft-" + tag + ".jar");
                Path tmp = dir.resolve("NotMineCraft-" + tag + ".jar.part");
                download(url, tmp);
                Files.move(tmp, jar, StandardCopyOption.REPLACE_EXISTING);
                SwingUtilities.invokeLater(() -> {
                    latestTag = null;
                    latestLabel.setText("Latest release: " + tag);
                    refreshLabels();
                    setStatus("Downloaded " + tag);
                    play(jar);
                });
            } catch (Exception e) {
                SwingUtilities.invokeLater(() -> setStatus("Download failed: " + e.getMessage()));
            } finally {
                SwingUtilities.invokeLater(() -> {
                    checkButton.setEnabled(true);
                    playButton.setEnabled(true);
                });
            }
        }, "download").start();
    }

    private void playInstalled() {
        String installed = latestInstalled();
        if (installed == null) {
            setStatus("No version installed. Press Check for updates first");
            return;
        }
        Path jar = VERSIONS.resolve(installed).resolve("NotMineCraft-" + installed + ".jar");
        play(jar);
    }

    private void play(Path jar) {
        try {
            Path java = Path.of(System.getProperty("java.home"), "bin", "java.exe");
            if (!Files.exists(java)) java = Path.of(System.getProperty("java.home"), "bin", "java");
            ProcessBuilder pb = new ProcessBuilder(java.toString(), "-jar", jar.toString());
            pb.directory(BASE.toFile());
            pb.inheritIO();
            pb.start();
            setStatus("Started " + jar.getParent().getFileName());
        } catch (IOException e) {
            setStatus("Could not start game: " + e.getMessage());
        }
    }

    private record Release(String tag, String downloadUrl) {
    }

    private Release fetchLatestRelease() throws IOException, InterruptedException {
        String token = token();
        URI uri = URI.create("https://api.github.com/repos/" + repo() + "/releases/latest");
        HttpRequest req = HttpRequest.newBuilder(uri)
                .header("Authorization", "Bearer " + token)
                .header("Accept", "application/vnd.github+json")
                .header("X-GitHub-Api-Version", "2022-11-28")
                .header("User-Agent", "NotMineCraftLauncher")
                .GET()
                .build();
        HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
        if (res.statusCode() != 200) {
            throw new IOException("GitHub returned " + res.statusCode() + describe(res.body()));
        }
        String body = res.body();
        Matcher tagMatcher = Pattern.compile("\"tag_name\"\\s*:\\s*\"([^\"]+)\"").matcher(body);
        if (!tagMatcher.find()) throw new IOException("No tag in response");
        String tag = tagMatcher.group(1);

        Matcher assetsMatcher = Pattern.compile("\"assets\"\\s*:\\s*\\[(.*?)\\]", Pattern.DOTALL).matcher(body);
        if (!assetsMatcher.find()) throw new IOException("No assets in release " + tag);
        String assets = assetsMatcher.group(1);

        String expected = "NotMineCraft-" + tag + ".jar";
        Matcher assetMatcher = Pattern.compile("\"id\"\\s*:\\s*(\\d+)[^{}]*?\"name\"\\s*:\\s*\"([^\"]+)\"")
                .matcher(assets);
        while (assetMatcher.find()) {
            if (expected.equals(assetMatcher.group(2))) {
                String url = "https://api.github.com/repos/" + repo() + "/releases/assets/" + assetMatcher.group(1);
                return new Release(tag, url);
            }
        }
        throw new IOException("Release " + tag + " has no " + expected);
    }

    private static String describe(String body) {
        if (body == null || body.isBlank()) return "";
        String flat = body.replaceAll("\\s+", " ");
        return ": " + flat.substring(0, Math.min(160, flat.length()));
    }

    private void download(String url, Path target) throws IOException, InterruptedException {
        HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                .header("Authorization", "Bearer " + token())
                .header("Accept", "application/octet-stream")
                .header("X-GitHub-Api-Version", "2022-11-28")
                .header("User-Agent", "NotMineCraftLauncher")
                .GET()
                .build();
        HttpResponse<InputStream> res = http.send(req, HttpResponse.BodyHandlers.ofInputStream());
        if (res.statusCode() != 200) {
            try (InputStream in = res.body()) {
                throw new IOException("GitHub returned " + res.statusCode() + describe(new String(in.readAllBytes())));
            }
        }
        try (InputStream in = res.body()) {
            Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private String latestInstalled() {
        if (!Files.isDirectory(VERSIONS)) return null;
        List<String> tags = new ArrayList<>();
        try (Stream<Path> dirs = Files.list(VERSIONS)) {
            dirs.filter(Files::isDirectory).forEach(p -> {
                String tag = p.getFileName().toString();
                if (Files.exists(p.resolve("NotMineCraft-" + tag + ".jar"))) tags.add(tag);
            });
        } catch (IOException e) {
            return null;
        }
        return tags.stream().max(Comparator.comparing(LauncherMain::versionKey)).orElse(null);
    }

    private static String versionKey(String tag) {
        String v = tag.startsWith("v") ? tag.substring(1) : tag;
        String[] parts = v.split("[.\\-]");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 4; i++) {
            long n = 0;
            if (i < parts.length) {
                try {
                    n = Long.parseLong(parts[i].replaceAll("[^0-9]", ""));
                } catch (NumberFormatException ignored) {
                }
            }
            sb.append(String.format("%010d", n));
        }
        return sb.toString();
    }
}
