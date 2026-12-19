package self.twilight.launcher;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.ActionListener;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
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
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

public class LauncherMain {
    private static final String DEFAULT_REPO = "FlamingPhoenixOfficial/NebulaRPG";
    private static final String INSTANCE_VANILLA = "vanilla";

    private static final Path BASE = Path.of(System.getProperty("user.home"), ".nebulapg");
    private static final Path CONFIG = BASE.resolve("launcher.properties");
    private static final Path VERSIONS = BASE.resolve("versions");
    private static final Path INSTANCES = BASE.resolve("instances");

    // Theme
    static final Color BG = new Color(0x14171d);
    static final Color BAR = new Color(0x181b22);
    static final Color CARD = new Color(0x1c2028);
    static final Color BORDER = new Color(0x2d323d);
    static final Color TEXT = new Color(0xe8eaee);
    static final Color MUTED = new Color(0x8b919c);
    static final Color GREEN = new Color(0x23a55a);
    static final Color GREEN_HOVER = new Color(0x2bbd6b);
    static final Color BTN = new Color(0x262b34);
    static final Color BTN_HOVER = new Color(0x323945);
    static final Color AMBER_BG = new Color(0xf5b84a, true);
    static final Color AMBER_FG = new Color(0xf5b84a);
    static final Color GREEN_FG = new Color(0x4ade80);
    static final Color GREEN_BG = new Color(0x4ade80, true);

    private final HttpClient http = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    private JFrame frame;
    private JLabel versionPill;
    private JLabel installedValue;
    private Pill installedPill;
    private JLabel latestValue;
    private Pill latestPill;
    private JLabel statusLine;
    private JComboBox<Instance> instanceBox;
    private JButton checkButton;
    private RoundedButton playButton;
    private JLabel footerCaption;
    private JLabel footerDetail;

    private final SupabaseAuth auth = new SupabaseAuth();
    private SupabaseAuth.Session session;
    private RoundedButton accountButton;

    private final List<Instance> instances = new ArrayList<>();
    private Instance selected;
    private String latestTag = null;
    private String latestAssetUrl = null;
    private boolean busy = false;

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> new LauncherMain().show());
    }

    private static String version() {
        String v = LauncherMain.class.getPackage().getImplementationVersion();
        return v == null ? "dev" : v;
    }

    // ------------------------------------------------------------------ UI

    private void show() {
        try {
            Files.createDirectories(VERSIONS);
            Files.createDirectories(INSTANCES);
        } catch (IOException ignored) {
        }

        loadInstances();
        restoreSession();
        startSessionRefresher();

        frame = new JFrame("NebulaRPG Launcher");
        frame.setUndecorated(true);
        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        frame.setResizable(false);

        JPanel root = new JPanel(new BorderLayout());
        root.setBackground(BG);
        root.add(buildTitleBar(), BorderLayout.NORTH);

        JPanel center = new JPanel(new BorderLayout());
        center.setBackground(BG);
        center.add(new Banner(), BorderLayout.NORTH);
        center.add(buildBody(), BorderLayout.CENTER);
        root.add(center, BorderLayout.CENTER);

        frame.setContentPane(root);
        frame.pack();
        frame.setSize(780, 560);
        frame.setLocationRelativeTo(null);

        JPanel glass = new JPanel(new BorderLayout());
        glass.setBorder(BorderFactory.createLineBorder(BORDER));
        glass.setOpaque(false);
        frame.setGlassPane(glass);
        glass.setVisible(true);

        frame.setVisible(true);
        refreshInstanceBox(selected);
    }

    private JPanel buildTitleBar() {
        JPanel bar = new JPanel(new BorderLayout());
        bar.setBackground(BAR);
        bar.setPreferredSize(new Dimension(0, 46));
        bar.setBorder(new EmptyBorder(0, 14, 0, 8));

        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        left.setOpaque(false);
        JLabel icon = new JLabel(new ImageIcon(drawLogo(20)));
        JLabel title = new JLabel("NebulaRPG Launcher");
        title.setFont(uiFont(Font.BOLD, 15));
        title.setForeground(TEXT);
        versionPill = new JLabel("v" + version());
        versionPill.setFont(uiFont(Font.BOLD, 11));
        versionPill.setForeground(new Color(0xc4c9d2));
        versionPill.setOpaque(true);
        versionPill.setBackground(new Color(0x2a2f39));
        versionPill.setBorder(new EmptyBorder(3, 9, 3, 9));
        left.add(icon);
        left.add(title);
        left.add(versionPill);

        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 6));
        right.setOpaque(false);
        accountButton = new RoundedButton("Sign in", BTN, TEXT, BTN_HOVER);
        accountButton.setFont(uiFont(Font.BOLD, 12));
        accountButton.setBorder(new EmptyBorder(5, 12, 5, 12));
        accountButton.setToolTipText("Account");
        accountButton.addActionListener(e -> accountDialog());
        right.add(accountButton);
        WindowButton min = new WindowButton(false);
        min.addActionListener(e -> frame.setState(Frame.ICONIFIED));
        WindowButton close = new WindowButton(true);
        close.addActionListener(e -> System.exit(0));
        right.add(min);
        right.add(close);

        bar.add(left, BorderLayout.WEST);
        bar.add(right, BorderLayout.EAST);

        MouseAdapter drag = new MouseAdapter() {
            private Point press;

            @Override
            public void mousePressed(MouseEvent e) {
                press = e.getLocationOnScreen();
            }

            @Override
            public void mouseDragged(MouseEvent e) {
                if (press == null) return;
                Point cur = e.getLocationOnScreen();
                frame.setLocation(frame.getX() + cur.x - press.x, frame.getY() + cur.y - press.y);
                press = cur;
            }
        };
        for (Component c : new Component[]{bar, left, title, icon, versionPill}) {
            c.addMouseListener(drag);
            c.addMouseMotionListener(drag);
        }
        return bar;
    }

    private JPanel buildBody() {
        JPanel body = new JPanel();
        body.setBackground(BG);
        body.setLayout(new BoxLayout(body, BoxLayout.Y_AXIS));
        body.setBorder(new EmptyBorder(14, 18, 14, 18));

        // Status card
        RoundedPanel status = new RoundedPanel(new GridLayout(0, 1, 0, 8));
        status.setBorder(new EmptyBorder(12, 14, 12, 14));

        JPanel row1 = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        row1.setOpaque(false);
        installedValue = new JLabel("Installed version: none");
        installedValue.setFont(uiFont(Font.PLAIN, 13));
        installedValue.setForeground(MUTED);
        installedPill = new Pill("Not Installed", AMBER_BG, AMBER_FG);
        JLabel dot = new JLabel("\u2022");
        dot.setForeground(MUTED);
        latestValue = new JLabel("Latest release: not checked");
        latestValue.setFont(uiFont(Font.PLAIN, 13));
        latestValue.setForeground(MUTED);
        latestPill = new Pill("Not checked", new Color(0x9aa1ad, true), new Color(0xc4c9d2));
        row1.add(installedValue);
        row1.add(installedPill);
        row1.add(dot);
        row1.add(latestValue);
        row1.add(latestPill);

        statusLine = new JLabel("Ready");
        statusLine.setFont(uiFont(Font.PLAIN, 12));
        statusLine.setForeground(MUTED);

        status.add(row1);
        status.add(statusLine);
        status.setAlignmentX(Component.LEFT_ALIGNMENT);
        body.add(status);
        body.add(Box.createVerticalStrut(10));

        // Instance row
        RoundedPanel instanceRow = new RoundedPanel(new FlowLayout(FlowLayout.LEFT, 10, 8));
        JLabel instLabel = new JLabel("Instance");
        instLabel.setFont(uiFont(Font.BOLD, 12));
        instLabel.setForeground(MUTED);

        instanceBox = new JComboBox<>();
        instanceBox.setPreferredSize(new Dimension(300, 30));
        instanceBox.setFont(uiFont(Font.PLAIN, 13));
        instanceBox.setBackground(BTN);
        instanceBox.setForeground(TEXT);
        instanceBox.setFocusable(false);
        instanceBox.setBorder(BorderFactory.createLineBorder(BORDER));
        instanceBox.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int index,
                                                          boolean isSelected, boolean cellHasFocus) {
                JLabel l = (JLabel) super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
                l.setText(value == null ? "" : value.toString());
                l.setBorder(new EmptyBorder(4, 8, 4, 8));
                l.setBackground(isSelected ? BTN_HOVER : BTN);
                l.setForeground(TEXT);
                return l;
            }
        });
        instanceBox.addActionListener(e -> {
            Instance picked = (Instance) instanceBox.getSelectedItem();
            if (picked != null && picked != selected) {
                selected = picked;
                saveLastInstance(picked.id);
                refresh();
            }
        });

        RoundedButton newInstance = new RoundedButton("+ New Instance", BTN, TEXT, BTN_HOVER);
        newInstance.addActionListener(e -> newInstanceDialog());

        instanceRow.add(instLabel);
        instanceRow.add(instanceBox);
        instanceRow.add(newInstance);
        instanceRow.setAlignmentX(Component.LEFT_ALIGNMENT);
        body.add(instanceRow);

        body.add(Box.createVerticalGlue());

        // Footer
        JPanel footer = new JPanel(new BorderLayout(10, 0));
        footer.setOpaque(false);
        footer.setAlignmentX(Component.LEFT_ALIGNMENT);

        JPanel footLeft = new JPanel();
        footLeft.setOpaque(false);
        footLeft.setLayout(new BoxLayout(footLeft, BoxLayout.Y_AXIS));
        footerCaption = new JLabel("Ready to Install");
        footerCaption.setFont(uiFont(Font.BOLD, 13));
        footerCaption.setForeground(TEXT);
        footerDetail = new JLabel("Latest Release: none \u2022 Installed: none");
        footerDetail.setFont(uiFont(Font.PLAIN, 12));
        footerDetail.setForeground(MUTED);
        footLeft.add(footerCaption);
        footLeft.add(Box.createVerticalStrut(4));
        footLeft.add(footerDetail);

        checkButton = new RoundedButton("Check for updates", BTN, TEXT, BTN_HOVER);
        checkButton.addActionListener(e -> checkForUpdates());
        JPanel footCenter = new JPanel(new FlowLayout(FlowLayout.CENTER, 0, 0));
        footCenter.setOpaque(false);
        footCenter.add(checkButton);

        JPanel footRight = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        footRight.setOpaque(false);
        playButton = new RoundedButton("Install & Play", GREEN, Color.WHITE, GREEN_HOVER);
        playButton.setFont(uiFont(Font.BOLD, 14));
        playButton.addActionListener(e -> installAndPlay());
        GearButton gear = new GearButton();
        gear.setToolTipText("Settings");
        gear.addActionListener(e -> settingsDialog());
        footRight.add(playButton);
        footRight.add(gear);

        footer.add(footLeft, BorderLayout.WEST);
        footer.add(footCenter, BorderLayout.CENTER);
        footer.add(footRight, BorderLayout.EAST);
        body.add(footer);

        // Keep BoxLayout from stretching rows; only the glue may grow.
        for (Component c : body.getComponents()) {
            if (c instanceof Box.Filler) continue;
            c.setMaximumSize(new Dimension(Integer.MAX_VALUE, c.getPreferredSize().height));
        }

        return body;
    }

    // ------------------------------------------------------------ State/UI

    private void refresh() {
        String installed = selected == null ? null : installedTagFor(selected);
        String plain = installed == null ? null : stripV(installed);

        installedValue.setText("Installed version: " + (plain == null ? "none" : plain));
        if (installed == null) {
            installedPill.set("Not Installed", AMBER_BG, AMBER_FG);
        } else if (latestTag != null && !latestTag.equals(installed)) {
            installedPill.set("Update available", AMBER_BG, AMBER_FG);
        } else {
            installedPill.set("Installed", GREEN_BG, GREEN_FG);
        }

        if (latestTag == null) {
            latestValue.setText("Latest release: not checked");
            latestPill.set("Not checked", new Color(0x9aa1ad, true), new Color(0xc4c9d2));
        } else {
            latestValue.setText("Latest release: " + latestTag);
            boolean upToDate = installed != null && installed.equals(latestTag);
            if (upToDate) latestPill.set("Up to date", GREEN_BG, GREEN_FG);
            else latestPill.set(latestTag + " available", GREEN_BG, GREEN_FG);
        }

        boolean loggedIn = session != null;
        if (accountButton != null) {
            accountButton.setText(loggedIn ? shortEmail(session.email) : "Sign in");
            accountButton.setToolTipText(loggedIn ? "Signed in as " + session.email : "Sign in or create an account");
        }

        boolean canPlay = loggedIn && (latestTag != null || installed != null);
        playButton.setEnabled(canPlay && !busy);
        checkButton.setEnabled(!busy);
        if (!loggedIn) {
            playButton.setText("Sign in to Play");
        } else {
            playButton.setText(latestTag != null && (installed == null || !installed.equals(latestTag))
                    ? "Install & Play" : "Play");
        }

        if (!loggedIn) {
            footerCaption.setText("Sign in Required");
        } else if (latestTag != null && (installed == null || !installed.equals(latestTag))) {
            footerCaption.setText("Ready to Install");
        } else if (installed != null) {
            footerCaption.setText("Ready to Play");
        } else {
            footerCaption.setText("Not Installed");
        }
        footerDetail.setText("Latest Release: " + (latestTag == null ? "not checked" : latestTag)
                + " \u2022 Installed: " + (plain == null ? "none" : plain));

        if (!busy && statusLine.getText().isEmpty()) statusLine.setText("Ready");
        frame.revalidate();
        frame.repaint();
    }

    private void setStatus(String text) {
        SwingUtilities.invokeLater(() -> {
            statusLine.setText(text);
            refresh();
        });
    }

    private void setBusy(boolean value) {
        busy = value;
        checkButton.setEnabled(!busy);
        playButton.setEnabled(!busy && session != null
                && (latestTag != null || (selected != null && installedTagFor(selected) != null)));
    }

    // ------------------------------------------------------------- Actions

    private void checkForUpdates() {
        setBusy(true);
        setStatus("Checking GitHub releases...");
        new Thread(() -> {
            try {
                Release release = fetchLatestRelease();
                SwingUtilities.invokeLater(() -> {
                    latestTag = release.tag;
                    latestAssetUrl = release.downloadUrl;
                    busy = false;
                    String installed = selected == null ? null : installedTagFor(selected);
                    if (release.tag.equals(installed)) {
                        statusLine.setText("You have the latest version");
                    } else {
                        statusLine.setText("Update available: " + release.tag + " (ready to download & play)");
                    }
                    refresh();
                });
            } catch (Exception e) {
                SwingUtilities.invokeLater(() -> {
                    statusLine.setText("Check failed: " + e.getMessage());
                    busy = false;
                    refresh();
                });
            }
        }, "release-check").start();
    }

    private void installAndPlay() {
        if (busy || selected == null) return;
        if (session == null) {
            accountDialog();
            return;
        }
        Instance inst = selected;
        String tag = latestTag;
        String installed = installedTagFor(inst);

        if (tag != null && !tag.equals(installed)) {
            String url = latestAssetUrl;
            if (url == null) return;
            setBusy(true);
            setStatus("Downloading " + tag + "...");
            new Thread(() -> {
                try {
                    Path dir = VERSIONS.resolve(tag);
                    Files.createDirectories(dir);
                    String version = stripV(tag);
                    Path jar = dir.resolve("NebulaRPG-" + version + ".jar");
                    Path tmp = dir.resolve("NebulaRPG-" + version + ".jar.part");
                    download(url, tmp);
                    Files.move(tmp, jar, StandardCopyOption.REPLACE_EXISTING);
                    SwingUtilities.invokeLater(() -> {
                        inst.version = tag;
                        saveInstance(inst);
                        busy = false;
                        statusLine.setText("Downloaded " + tag + " for " + inst.name);
                        refresh();
                        launch(inst, jar, tag);
                    });
                } catch (Exception e) {
                    SwingUtilities.invokeLater(() -> {
                        busy = false;
                        statusLine.setText("Download failed: " + e.getMessage());
                        refresh();
                    });
                }
            }, "download").start();
            return;
        }

        String useTag = installed != null ? installed : tag;
        Path jar = jarFor(useTag);
        if (jar == null) {
            setStatus("No version installed. Press Check for updates first");
            return;
        }
        launch(inst, jar, useTag);
    }

    private void launch(Instance inst, Path jar, String tag) {
        try {
            Path java = Path.of(System.getProperty("java.home"), "bin", "java.exe");
            if (!Files.exists(java)) java = Path.of(System.getProperty("java.home"), "bin", "java");

            List<String> cmd = new ArrayList<>();
            cmd.add(java.toString());
            // Vanilla instances run the game jar alone: no mods, no extra classpath.
            if (INSTANCE_VANILLA.equals(inst.type)) {
                cmd.add("-Dnebulapg.vanilla=true");
            }
            cmd.add("-jar");
            cmd.add(jar.toString());

            ProcessBuilder pb = new ProcessBuilder(cmd);
            pb.directory(inst.dir.toFile());
            pb.inheritIO();
            pb.start();

            if (inst.version == null || !inst.version.equals(tag)) {
                inst.version = tag;
                saveInstance(inst);
            }
            setStatus("Started " + inst.name + " (" + tag + ")");
            refresh();
        } catch (IOException e) {
            setStatus("Could not start game: " + e.getMessage());
        }
    }

    // ------------------------------------------------------------- Account

    private static String shortEmail(String email) {
        if (email == null) return "Account";
        return email.length() <= 24 ? email : email.substring(0, 22) + "\u2026";
    }

    /**
     * Restores a saved session on startup. Only the encrypted refresh token is on disk,
     * so it is exchanged for a fresh session. The access token stays in memory only.
     */
    private void restoreSession() {
        Thread t = new Thread(() -> {
            String storedRefresh = auth.loadStoredRefreshToken();
            if (storedRefresh == null) return;
            try {
                SupabaseAuth.Session fresh = auth.refresh(storedRefresh, null);
                auth.storeRefreshToken(fresh.refreshToken);
                SwingUtilities.invokeLater(() -> {
                    session = fresh;
                    refresh();
                });
            } catch (Exception e) {
                auth.clearStoredSession();
                SwingUtilities.invokeLater(this::refresh);
            }
        }, "session-restore");
        t.setDaemon(true);
        t.start();
    }

    /** Refreshes the session in the background before it expires. */
    private void startSessionRefresher() {
        javax.swing.Timer timer = new javax.swing.Timer(5 * 60 * 1000, e -> {
            SupabaseAuth.Session current = session;
            if (current == null) return;
            long now = System.currentTimeMillis() / 1000L;
            if (current.expiresAt - now > 15 * 60) return;
            Thread t = new Thread(() -> {
                try {
                    SupabaseAuth.Session fresh = auth.refresh(current.refreshToken, current.email);
                    if (session == null || !fresh.userId.equals(session.userId)) return;
                    auth.storeRefreshToken(fresh.refreshToken);
                    SwingUtilities.invokeLater(() -> {
                        session = fresh;
                        refresh();
                    });
                } catch (Exception ex) {
                    SwingUtilities.invokeLater(() -> {
                        session = null;
                        auth.clearStoredSession();
                        setStatus("Session expired. Please sign in again.");
                        refresh();
                    });
                }
            }, "session-refresh");
            t.setDaemon(true);
            t.start();
        });
        timer.setRepeats(true);
        timer.start();
    }

    private void accountDialog() {
        JDialog dialog = new JDialog(frame, "NebulaRPG Account", true);
        dialog.setResizable(false);
        if (session != null) {
            showSignedInDialog(dialog);
        } else {
            showAuthDialog(dialog);
        }
        dialog.setLocationRelativeTo(frame);
        dialog.setVisible(true);
    }

    private void showSignedInDialog(JDialog dialog) {
        SupabaseAuth.Session current = session;
        JPanel content = new JPanel();
        content.setBackground(CARD);
        content.setLayout(new BoxLayout(content, BoxLayout.Y_AXIS));
        content.setBorder(new EmptyBorder(18, 18, 18, 18));

        JLabel heading = new JLabel("Signed in");
        heading.setFont(uiFont(Font.BOLD, 15));
        heading.setForeground(TEXT);
        heading.setAlignmentX(Component.LEFT_ALIGNMENT);
        content.add(heading);
        content.add(Box.createVerticalStrut(10));
        content.add(infoLabel("Email: " + current.email));
        content.add(infoLabel("User ID: " + current.userId));
        content.add(Box.createVerticalStrut(16));

        JLabel deleteMsg = new JLabel(" ");
        deleteMsg.setFont(uiFont(Font.PLAIN, 12));
        deleteMsg.setForeground(new Color(0xf5b84a));
        deleteMsg.setAlignmentX(Component.LEFT_ALIGNMENT);
        content.add(deleteMsg);
        content.add(Box.createVerticalStrut(6));

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        buttons.setOpaque(false);
        buttons.setAlignmentX(Component.LEFT_ALIGNMENT);
        RoundedButton delete = new RoundedButton("Delete account", new Color(0x3a2226), new Color(0xff9a90), new Color(0x4c2b30));
        RoundedButton signOut = new RoundedButton("Sign out", BTN, TEXT, BTN_HOVER);
        RoundedButton close = new RoundedButton("Close", GREEN, Color.WHITE, GREEN_HOVER);

        signOut.addActionListener(e -> {
            signOut.setEnabled(false);
            Thread t = new Thread(() -> {
                auth.signOut(current);
                auth.clearStoredSession();
                SwingUtilities.invokeLater(() -> {
                    session = null;
                    dialog.dispose();
                    setStatus("Signed out");
                    refresh();
                });
            }, "sign-out");
            t.setDaemon(true);
            t.start();
        });

        delete.addActionListener(e -> {
            int choice = JOptionPane.showConfirmDialog(dialog,
                    "This permanently deletes your NebulaRPG account and all its data.\n"
                            + "This cannot be undone. Delete your account?",
                    "Delete account", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
            if (choice != JOptionPane.YES_OPTION) return;
            delete.setEnabled(false);
            signOut.setEnabled(false);
            close.setEnabled(false);
            deleteMsg.setForeground(MUTED);
            deleteMsg.setText("Deleting account...");
            Thread t = new Thread(() -> {
                try {
                    auth.deleteAccount(current);
                    auth.clearStoredSession();
                    SwingUtilities.invokeLater(() -> {
                        session = null;
                        dialog.dispose();
                        setStatus("Account deleted");
                        refresh();
                    });
                } catch (SupabaseAuth.AuthException ex) {
                    String msg = ex.getMessage() == null ? "" : ex.getMessage();
                    if (msg.contains("Account service error (401)") || msg.toLowerCase(Locale.ROOT).contains("jwt")) {
                        msg = "Your session expired. Sign out and sign in again, then delete your account.";
                    }
                    showDeleteError(deleteMsg, msg, delete, signOut, close);
                } catch (Exception ex) {
                    showDeleteError(deleteMsg, "Something went wrong. Please try again.", delete, signOut, close);
                }
            }, "delete-account");
            t.setDaemon(true);
            t.start();
        });

        close.addActionListener(e -> dialog.dispose());
        buttons.add(delete);
        buttons.add(signOut);
        buttons.add(close);
        content.add(buttons);

        dialog.setContentPane(content);
        dialog.pack();
    }

    private void showDeleteError(JLabel msgLabel, String msg, RoundedButton delete, RoundedButton signOut, RoundedButton close) {
        SwingUtilities.invokeLater(() -> {
            msgLabel.setForeground(new Color(0xf5b84a));
            msgLabel.setText("<html>" + escapeHtml(msg) + "</html>");
            delete.setEnabled(true);
            signOut.setEnabled(true);
            close.setEnabled(true);
        });
    }

    private void showAuthDialog(JDialog dialog) {
        // Closing the window with X must dispose it, so a pending Discord sign in is cancelled.
        dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        final AtomicReference<DiscordOAuth.Pending> discordFlow = new AtomicReference<>();
        dialog.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosed(WindowEvent e) {
                DiscordOAuth.Pending flow = discordFlow.get();
                if (flow != null) flow.cancel();
            }
        });

        JPanel content = new JPanel();
        content.setBackground(CARD);
        content.setLayout(new BoxLayout(content, BoxLayout.Y_AXIS));
        content.setBorder(new EmptyBorder(18, 18, 18, 18));

        JLabel heading = new JLabel("Sign in");
        heading.setFont(uiFont(Font.BOLD, 15));
        heading.setForeground(TEXT);
        heading.setAlignmentX(Component.LEFT_ALIGNMENT);

        JLabel emailLabel = fieldLabel("Email");
        JTextField emailField = textField();

        JLabel passwordLabel = fieldLabel("Password");
        JPasswordField passwordField = passwordField();

        JLabel confirmLabel = fieldLabel("Confirm password");
        JPasswordField confirmField = passwordField();

        JLabel hint = new JLabel("Use at least " + SupabaseAuth.MIN_PASSWORD_LENGTH + " characters.");
        hint.setFont(uiFont(Font.PLAIN, 11));
        hint.setForeground(MUTED);
        hint.setAlignmentX(Component.LEFT_ALIGNMENT);

        JLabel message = new JLabel(" ");
        message.setFont(uiFont(Font.PLAIN, 12));
        message.setForeground(new Color(0xf5b84a));
        message.setAlignmentX(Component.LEFT_ALIGNMENT);

        RoundedButton discord = new RoundedButton("Sign in with Discord", new Color(0x5865f2), Color.WHITE, new Color(0x4752c4));
        discord.setAlignmentX(Component.LEFT_ALIGNMENT);
        discord.setMaximumSize(new Dimension(340, 38));
        discord.setPreferredSize(new Dimension(340, 38));
        discord.setBorder(new EmptyBorder(8, 16, 8, 16));
        discord.setToolTipText("Open Discord in your browser and sign in");

        JLabel orLabel = new JLabel("or use your email");
        orLabel.setFont(uiFont(Font.PLAIN, 11));
        orLabel.setForeground(MUTED);
        orLabel.setAlignmentX(Component.LEFT_ALIGNMENT);

        RoundedButton submit = new RoundedButton("Sign in", GREEN, Color.WHITE, GREEN_HOVER);
        RoundedButton toggle = new RoundedButton("Need an account? Create one", BTN, TEXT, BTN_HOVER);
        toggle.setFont(uiFont(Font.PLAIN, 12));
        RoundedButton forgot = new RoundedButton("Forgot password?", BTN, TEXT, BTN_HOVER);
        forgot.setFont(uiFont(Font.PLAIN, 12));
        forgot.setBorder(new EmptyBorder(6, 10, 6, 10));
        forgot.setToolTipText("Send a password reset link to your email");
        RoundedButton resend = new RoundedButton("Resend confirmation email", BTN, TEXT, BTN_HOVER);
        resend.setFont(uiFont(Font.PLAIN, 12));
        resend.setBorder(new EmptyBorder(6, 10, 6, 10));
        resend.setToolTipText("Send a new email confirmation link");
        final boolean[] resendWanted = {false};

        JLabel forgotNote = new JLabel("<html>Enter your email. We will send you a link to<br>choose a new password.</html>");
        forgotNote.setFont(uiFont(Font.PLAIN, 12));
        forgotNote.setForeground(MUTED);
        forgotNote.setAlignmentX(Component.LEFT_ALIGNMENT);

        // 0 = sign in, 1 = create account, 2 = forgot password
        final int[] mode = {0};

        Runnable applyMode = () -> {
            boolean create = mode[0] == 1;
            boolean forgotMode = mode[0] == 2;
            heading.setText(create ? "Create account" : forgotMode ? "Reset password" : "Sign in");
            submit.setText(create ? "Create account" : forgotMode ? "Send reset email" : "Sign in");
            toggle.setText(create ? "Already have an account? Sign in"
                    : forgotMode ? "Back to sign in" : "Need an account? Create one");
            passwordLabel.setVisible(!forgotMode);
            passwordField.setVisible(!forgotMode);
            confirmLabel.setVisible(create);
            confirmField.setVisible(create);
            hint.setVisible(create);
            forgot.setVisible(!create && !forgotMode);
            resend.setVisible(!create && !forgotMode && resendWanted[0]);
            forgotNote.setVisible(forgotMode);
            discord.setVisible(!forgotMode);
            discord.setText(create ? "Sign up with Discord" : "Sign in with Discord");
            orLabel.setVisible(!forgotMode);
            message.setForeground(new Color(0xf5b84a));
            message.setText(" ");
            dialog.pack();
        };

        toggle.addActionListener(e -> {
            mode[0] = mode[0] == 0 ? 1 : 0;
            applyMode.run();
        });

        Consumer<String> showError = text -> SwingUtilities.invokeLater(() -> {
            submit.setEnabled(true);
            toggle.setEnabled(true);
            discord.setEnabled(true);
            emailField.setEnabled(true);
            passwordField.setEnabled(true);
            confirmField.setEnabled(true);
            forgot.setEnabled(true);
            resend.setEnabled(true);
            message.setForeground(new Color(0xf5b84a));
            message.setText("<html>" + escapeHtml(text) + "</html>");
        });

        discord.addActionListener(e -> {
            if (discordFlow.get() != null) return;
            message.setForeground(MUTED);
            message.setText("Opening Discord in your browser...");
            submit.setEnabled(false);
            toggle.setEnabled(false);
            discord.setEnabled(false);
            emailField.setEnabled(false);
            passwordField.setEnabled(false);
            confirmField.setEnabled(false);
            forgot.setEnabled(false);
            resend.setEnabled(false);

            Thread t = new Thread(() -> {
                DiscordOAuth.Pending flow = null;
                try {
                    String verifier = DiscordOAuth.newVerifier();
                    String challenge = DiscordOAuth.challenge(verifier);
                    flow = DiscordOAuth.start();
                    discordFlow.set(flow);
                    DiscordOAuth.openBrowser(SupabaseAuth.discordAuthorizeUrl(DiscordOAuth.REDIRECT_URI, challenge));
                    SwingUtilities.invokeLater(() -> {
                        message.setForeground(MUTED);
                        message.setText("<html>Finish signing in with Discord in your browser.<br>This window updates by itself.</html>");
                    });
                    String code = DiscordOAuth.waitForCode(flow);
                    flow.close();
                    // The dialog may have been closed just as Discord sent the code back.
                    if (!dialog.isDisplayable()) {
                        throw new DiscordOAuth.CancelledException();
                    }
                    SupabaseAuth.Session signedIn = auth.signInWithPkce(code, verifier);
                    auth.storeRefreshToken(signedIn.refreshToken);
                    SwingUtilities.invokeLater(() -> {
                        session = signedIn;
                        dialog.dispose();
                        setStatus("Signed in as " + signedIn.email);
                        refresh();
                    });
                } catch (DiscordOAuth.CancelledException ex) {
                    // The dialog was closed. Nothing to show.
                } catch (SupabaseAuth.AuthException ex) {
                    showError.accept(ex.getMessage() == null ? "Discord sign in failed. Please try again." : ex.getMessage());
                } catch (DiscordOAuth.FlowException ex) {
                    showError.accept(ex.getMessage());
                } catch (Exception ex) {
                    showError.accept("Something went wrong. Please try again.");
                } finally {
                    if (flow != null) flow.close();
                    discordFlow.compareAndSet(flow, null);
                }
            }, "discord-sign-in");
            t.setDaemon(true);
            t.start();
        });

        forgot.addActionListener(e -> {
            mode[0] = 2;
            applyMode.run();
            emailField.requestFocusInWindow();
        });

        resend.addActionListener(e -> {
            String email = emailField.getText().trim();
            if (!isValidEmail(email)) {
                message.setForeground(new Color(0xf5b84a));
                message.setText("Enter a valid email address.");
                return;
            }
            resend.setEnabled(false);
            message.setForeground(MUTED);
            message.setText("Sending confirmation email...");
            Thread t = new Thread(() -> {
                try {
                    auth.resendConfirmation(email);
                    SwingUtilities.invokeLater(() -> {
                        resend.setEnabled(true);
                        message.setForeground(GREEN_FG);
                        message.setText("<html>If this account is not confirmed yet, a new<br>confirmation email is on its way. Check your inbox.</html>");
                    });
                } catch (SupabaseAuth.AuthException ex) {
                    SwingUtilities.invokeLater(() -> {
                        resend.setEnabled(true);
                        message.setForeground(new Color(0xf5b84a));
                        message.setText("<html>" + escapeHtml(ex.getMessage()) + "</html>");
                    });
                } catch (Exception ex) {
                    SwingUtilities.invokeLater(() -> {
                        resend.setEnabled(true);
                        message.setForeground(new Color(0xf5b84a));
                        message.setText("Something went wrong. Please try again.");
                    });
                }
            }, "resend-confirmation");
            t.setDaemon(true);
            t.start();
        });

        Runnable submitAction = () -> {
            String email = emailField.getText().trim();
            String password = new String(passwordField.getPassword());
            String confirm = new String(confirmField.getPassword());
            boolean create = mode[0] == 1;
            boolean forgotMode = mode[0] == 2;

            if (!isValidEmail(email)) {
                message.setText("Enter a valid email address.");
                return;
            }
            if (create) {
                if (password.length() < SupabaseAuth.MIN_PASSWORD_LENGTH) {
                    message.setText("Password must be at least " + SupabaseAuth.MIN_PASSWORD_LENGTH + " characters.");
                    return;
                }
                if (!password.equals(confirm)) {
                    message.setText("Passwords do not match.");
                    return;
                }
            } else if (!forgotMode && password.isEmpty()) {
                message.setText("Enter your password.");
                return;
            }

            message.setForeground(MUTED);
            message.setText(forgotMode ? "Sending reset email..." : create ? "Creating account..." : "Signing in...");
            submit.setEnabled(false);
            toggle.setEnabled(false);
            discord.setEnabled(false);
            emailField.setEnabled(false);
            passwordField.setEnabled(false);
            confirmField.setEnabled(false);

            Thread t = new Thread(() -> {
                try {
                    if (forgotMode) {
                        auth.resetPassword(email);
                        SwingUtilities.invokeLater(() -> {
                            message.setForeground(GREEN_FG);
                            message.setText("<html>If an account exists for that email, a reset<br>link is on its way. Check your inbox.</html>");
                            submit.setEnabled(true);
                            toggle.setEnabled(true);
                            discord.setEnabled(true);
                            emailField.setEnabled(true);
                            passwordField.setEnabled(true);
                            confirmField.setEnabled(true);
                        });
                        return;
                    }
                    SupabaseAuth.Session newSession;
                    boolean needsConfirm = false;
                    if (create) {
                        SupabaseAuth.SignUpResult result = auth.signUp(email, password);
                        needsConfirm = result.needsEmailConfirmation;
                        newSession = result.session;
                    } else {
                        newSession = auth.signIn(email, password);
                    }
                    if (needsConfirm) {
                        SwingUtilities.invokeLater(() -> {
                            message.setForeground(GREEN_FG);
                            message.setText("<html>Account created. Check your email and click the<br>confirmation link, then sign in here.</html>");
                            passwordField.setText("");
                            confirmField.setText("");
                            submit.setEnabled(true);
                            toggle.setEnabled(true);
                            discord.setEnabled(true);
                            emailField.setEnabled(true);
                            passwordField.setEnabled(true);
                            confirmField.setEnabled(true);
                            mode[0] = 0;
                            resendWanted[0] = true;
                            applyMode.run();
                            message.setForeground(GREEN_FG);
                            message.setText("<html>Account created. Check your email and click the<br>confirmation link, then sign in here.</html>");
                        });
                        return;
                    }
                    final SupabaseAuth.Session signedIn = newSession;
                    auth.storeRefreshToken(signedIn.refreshToken);
                    SwingUtilities.invokeLater(() -> {
                        session = signedIn;
                        dialog.dispose();
                        setStatus("Signed in as " + signedIn.email);
                        refresh();
                    });
                } catch (SupabaseAuth.AuthException ex) {
                    if (ex.getMessage() != null && ex.getMessage().contains("confirm your email")) {
                        resendWanted[0] = true;
                    }
                    SwingUtilities.invokeLater(() -> {
                        message.setForeground(new Color(0xf5b84a));
                        message.setText("<html>" + escapeHtml(ex.getMessage()) + "</html>");
                        submit.setEnabled(true);
                        toggle.setEnabled(true);
                        discord.setEnabled(true);
                        emailField.setEnabled(true);
                        passwordField.setEnabled(true);
                        confirmField.setEnabled(true);
                        applyMode.run();
                        message.setForeground(new Color(0xf5b84a));
                        message.setText("<html>" + escapeHtml(ex.getMessage()) + "</html>");
                    });
                } catch (Exception ex) {
                    SwingUtilities.invokeLater(() -> {
                        message.setForeground(new Color(0xf5b84a));
                        message.setText("Something went wrong. Please try again.");
                        submit.setEnabled(true);
                        toggle.setEnabled(true);
                        discord.setEnabled(true);
                        emailField.setEnabled(true);
                        passwordField.setEnabled(true);
                        confirmField.setEnabled(true);
                    });
                }
            }, "auth-request");
            t.setDaemon(true);
            t.start();
        };

        submit.addActionListener(e -> submitAction.run());
        emailField.addActionListener(e -> passwordField.requestFocusInWindow());
        passwordField.addActionListener(e -> {
            if (mode[0] == 1) confirmField.requestFocusInWindow();
            else submitAction.run();
        });
        confirmField.addActionListener(e -> submitAction.run());

        content.add(heading);
        content.add(Box.createVerticalStrut(10));
        content.add(discord);
        content.add(Box.createVerticalStrut(8));
        content.add(orLabel);
        content.add(Box.createVerticalStrut(8));
        content.add(forgotNote);
        content.add(Box.createVerticalStrut(4));
        content.add(emailLabel);
        content.add(Box.createVerticalStrut(5));
        content.add(emailField);
        content.add(Box.createVerticalStrut(10));
        content.add(passwordLabel);
        content.add(Box.createVerticalStrut(5));
        content.add(passwordField);
        content.add(Box.createVerticalStrut(4));
        content.add(forgot);
        content.add(Box.createVerticalStrut(2));
        content.add(resend);
        content.add(Box.createVerticalStrut(10));
        content.add(confirmLabel);
        content.add(Box.createVerticalStrut(5));
        content.add(confirmField);
        content.add(Box.createVerticalStrut(6));
        content.add(hint);
        content.add(Box.createVerticalStrut(10));
        content.add(message);
        content.add(Box.createVerticalStrut(12));

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        buttons.setOpaque(false);
        buttons.setAlignmentX(Component.LEFT_ALIGNMENT);
        RoundedButton cancel = new RoundedButton("Cancel", BTN, TEXT, BTN_HOVER);
        cancel.addActionListener(e -> dialog.dispose());
        buttons.add(toggle);
        buttons.add(cancel);
        buttons.add(submit);
        content.add(buttons);

        dialog.setContentPane(content);
        mode[0] = 0;
        applyMode.run();
    }

    private static JLabel fieldLabel(String text) {
        JLabel l = new JLabel(text);
        l.setFont(uiFont(Font.BOLD, 12));
        l.setForeground(MUTED);
        l.setAlignmentX(Component.LEFT_ALIGNMENT);
        return l;
    }

    private static JTextField textField() {
        JTextField f = new JTextField();
        f.setMaximumSize(new Dimension(340, 32));
        f.setPreferredSize(new Dimension(340, 32));
        f.setFont(uiFont(Font.PLAIN, 13));
        f.setBackground(BTN);
        f.setForeground(TEXT);
        f.setCaretColor(TEXT);
        f.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(BORDER), new EmptyBorder(4, 8, 4, 8)));
        f.setAlignmentX(Component.LEFT_ALIGNMENT);
        return f;
    }

    private static JPasswordField passwordField() {
        JPasswordField f = new JPasswordField();
        f.setMaximumSize(new Dimension(340, 32));
        f.setPreferredSize(new Dimension(340, 32));
        f.setFont(uiFont(Font.PLAIN, 13));
        f.setBackground(BTN);
        f.setForeground(TEXT);
        f.setCaretColor(TEXT);
        f.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(BORDER), new EmptyBorder(4, 8, 4, 8)));
        f.setAlignmentX(Component.LEFT_ALIGNMENT);
        return f;
    }

    private static boolean isValidEmail(String email) {
        return email != null && email.length() <= 254
                && email.matches("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");
    }

    private static String escapeHtml(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    // ------------------------------------------------------------ Dialogs

    private void newInstanceDialog() {
        JDialog dialog = new JDialog(frame, "New Instance", true);
        dialog.setResizable(false);
        JPanel content = new JPanel();
        content.setBackground(CARD);
        content.setLayout(new BoxLayout(content, BoxLayout.Y_AXIS));
        content.setBorder(new EmptyBorder(16, 16, 16, 16));

        JLabel nameLabel = new JLabel("Instance name");
        nameLabel.setFont(uiFont(Font.BOLD, 12));
        nameLabel.setForeground(MUTED);
        nameLabel.setAlignmentX(Component.LEFT_ALIGNMENT);

        JTextField nameField = new JTextField("New World");
        nameField.setMaximumSize(new Dimension(320, 32));
        nameField.setPreferredSize(new Dimension(320, 32));
        nameField.setBackground(BTN);
        nameField.setForeground(TEXT);
        nameField.setCaretColor(TEXT);
        nameField.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(BORDER), new EmptyBorder(4, 8, 4, 8)));
        nameField.setAlignmentX(Component.LEFT_ALIGNMENT);

        JLabel typeLabel = new JLabel("Game type");
        typeLabel.setFont(uiFont(Font.BOLD, 12));
        typeLabel.setForeground(MUTED);
        typeLabel.setAlignmentX(Component.LEFT_ALIGNMENT);

        String[] types = {"Vanilla \u2014 no mods"};
        JComboBox<String> typeBox = new JComboBox<>(types);
        typeBox.setMaximumSize(new Dimension(320, 32));
        typeBox.setPreferredSize(new Dimension(320, 32));
        typeBox.setBackground(BTN);
        typeBox.setForeground(TEXT);
        typeBox.setAlignmentX(Component.LEFT_ALIGNMENT);

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        buttons.setOpaque(false);
        buttons.setAlignmentX(Component.LEFT_ALIGNMENT);
        RoundedButton cancel = new RoundedButton("Cancel", BTN, TEXT, BTN_HOVER);
        cancel.addActionListener(e -> dialog.dispose());
        RoundedButton create = new RoundedButton("Create Instance", GREEN, Color.WHITE, GREEN_HOVER);
        create.addActionListener(e -> {
            String name = nameField.getText().trim();
            if (name.isEmpty()) name = "New World";
            Instance inst = createInstance(name, INSTANCE_VANILLA);
            if (inst != null) {
                dialog.dispose();
                refreshInstanceBox(inst);
                setStatus("Created instance " + inst.name + " (Vanilla, no mods)");
            } else {
                JOptionPane.showMessageDialog(dialog, "Could not create the instance folder.");
            }
        });
        buttons.add(cancel);
        buttons.add(create);

        content.add(nameLabel);
        content.add(Box.createVerticalStrut(6));
        content.add(nameField);
        content.add(Box.createVerticalStrut(12));
        content.add(typeLabel);
        content.add(Box.createVerticalStrut(6));
        content.add(typeBox);
        content.add(Box.createVerticalStrut(10));
        JLabel note = new JLabel("Vanilla instances load no mods.");
        note.setFont(uiFont(Font.PLAIN, 12));
        note.setForeground(MUTED);
        note.setAlignmentX(Component.LEFT_ALIGNMENT);
        content.add(note);
        content.add(Box.createVerticalStrut(14));
        content.add(buttons);

        dialog.setContentPane(content);
        dialog.pack();
        dialog.setLocationRelativeTo(frame);
        dialog.setVisible(true);
    }

    private void settingsDialog() {
        JDialog dialog = new JDialog(frame, "Settings", true);
        dialog.setResizable(false);
        JPanel content = new JPanel();
        content.setBackground(CARD);
        content.setLayout(new BoxLayout(content, BoxLayout.Y_AXIS));
        content.setBorder(new EmptyBorder(16, 16, 16, 16));

        JLabel title = new JLabel("Launcher settings");
        title.setFont(uiFont(Font.BOLD, 14));
        title.setForeground(TEXT);
        title.setAlignmentX(Component.LEFT_ALIGNMENT);
        content.add(title);
        content.add(Box.createVerticalStrut(10));
        content.add(infoLabel("Data folder: " + BASE));
        content.add(infoLabel("Instances folder: " + INSTANCES));
        content.add(infoLabel("Versions folder: " + VERSIONS));
        content.add(infoLabel("Release source: github.com/" + repo() + " (public, no token needed)"));
        content.add(Box.createVerticalStrut(14));

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        buttons.setOpaque(false);
        buttons.setAlignmentX(Component.LEFT_ALIGNMENT);
        RoundedButton open = new RoundedButton("Open folder", BTN, TEXT, BTN_HOVER);
        open.addActionListener(e -> {
            try {
                Desktop.getDesktop().open(BASE.toFile());
            } catch (Exception ex) {
                JOptionPane.showMessageDialog(dialog, "Could not open folder: " + ex.getMessage());
            }
        });
        RoundedButton close = new RoundedButton("Close", GREEN, Color.WHITE, GREEN_HOVER);
        close.addActionListener(e -> dialog.dispose());
        buttons.add(open);
        buttons.add(close);
        content.add(buttons);

        dialog.setContentPane(content);
        dialog.pack();
        dialog.setLocationRelativeTo(frame);
        dialog.setVisible(true);
    }

    private static JLabel infoLabel(String text) {
        JLabel l = new JLabel(text);
        l.setFont(uiFont(Font.PLAIN, 12));
        l.setForeground(MUTED);
        l.setAlignmentX(Component.LEFT_ALIGNMENT);
        l.setBorder(new EmptyBorder(2, 0, 2, 0));
        return l;
    }

    // ----------------------------------------------------------- Instances

    private static final class Instance {
        final String id;
        final Path dir;
        final String name;
        final String type;
        String version;

        Instance(String id, Path dir, String name, String type, String version) {
            this.id = id;
            this.dir = dir;
            this.name = name;
            this.type = type;
            this.version = version;
        }

        @Override
        public String toString() {
            String kind = INSTANCE_VANILLA.equals(type) ? "Vanilla \u2014 no mods" : type;
            return name + "  \u2022  " + kind;
        }
    }

    private void loadInstances() {
        instances.clear();
        if (Files.isDirectory(INSTANCES)) {
            try (Stream<Path> dirs = Files.list(INSTANCES)) {
                dirs.filter(Files::isDirectory).sorted().forEach(dir -> {
                    Instance inst = readInstance(dir);
                    if (inst != null) instances.add(inst);
                });
            } catch (IOException ignored) {
            }
        }
        if (instances.isEmpty()) {
            Instance fresh = createInstance("Vanilla", INSTANCE_VANILLA);
            if (fresh != null) instances.add(fresh);
        }
        String last = loadConfig().getProperty("lastInstance", "");
        selected = instances.stream().filter(i -> i.id.equals(last)).findFirst()
                .orElse(instances.get(0));
    }

    private Instance readInstance(Path dir) {
        Properties p = new Properties();
        Path file = dir.resolve("instance.properties");
        if (Files.exists(file)) {
            try (var in = Files.newInputStream(file)) {
                p.load(in);
            } catch (IOException ignored) {
            }
        }
        Instance inst = new Instance(
                dir.getFileName().toString(),
                dir,
                p.getProperty("name", dir.getFileName().toString()),
                p.getProperty("type", INSTANCE_VANILLA),
                p.getProperty("version", ""));
        if (inst.version.isEmpty()) inst.version = null;
        return inst;
    }

    private Instance createInstance(String displayName, String type) {
        String baseId = displayName.toLowerCase().replaceAll("[^a-z0-9]+", "-").replaceAll("(^-|-$)", "");
        if (baseId.isEmpty()) baseId = "instance";
        String id = baseId;
        int n = 2;
        while (Files.exists(INSTANCES.resolve(id))) {
            id = baseId + "-" + n++;
        }
        Path dir = INSTANCES.resolve(id);
        try {
            Files.createDirectories(dir);
            if (INSTANCE_VANILLA.equals(type)) {
                Files.createDirectories(dir.resolve("saves"));
            } else {
                Files.createDirectories(dir.resolve("mods"));
            }
            Instance inst = new Instance(id, dir, displayName, type, null);
            saveInstance(inst);
            return inst;
        } catch (IOException e) {
            return null;
        }
    }

    private void saveInstance(Instance inst) {
        Properties p = new Properties();
        p.setProperty("name", inst.name);
        p.setProperty("type", inst.type);
        p.setProperty("version", inst.version == null ? "" : inst.version);
        try {
            Files.createDirectories(inst.dir);
            try (var out = Files.newOutputStream(inst.dir.resolve("instance.properties"))) {
                p.store(out, "NebulaRPG instance");
            }
        } catch (IOException ignored) {
        }
    }

    private void refreshInstanceBox(Instance select) {
        ActionListener[] listeners = instanceBox.getActionListeners();
        for (ActionListener l : listeners) instanceBox.removeActionListener(l);
        DefaultComboBoxModel<Instance> model = new DefaultComboBoxModel<>();
        for (Instance i : instances) model.addElement(i);
        instanceBox.setModel(model);
        selected = select;
        instanceBox.setSelectedItem(select);
        for (ActionListener l : listeners) instanceBox.addActionListener(l);
        saveLastInstance(select.id);
        refresh();
    }

    // -------------------------------------------------------------- GitHub

    private record Release(String tag, String downloadUrl) {
    }

    private Release fetchLatestRelease() throws IOException, InterruptedException {
        URI uri = URI.create("https://api.github.com/repos/" + repo() + "/releases/latest");
        HttpRequest req = HttpRequest.newBuilder(uri)
                .header("Accept", "application/vnd.github+json")
                .header("X-GitHub-Api-Version", "2022-11-28")
                .header("User-Agent", "NebulaRPGLauncher")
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

        String version = stripV(tag);
        String expected = "NebulaRPG-" + version + ".jar";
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
                .header("Accept", "application/octet-stream")
                .header("X-GitHub-Api-Version", "2022-11-28")
                .header("User-Agent", "NebulaRPGLauncher")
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

    // ------------------------------------------------------------- Helpers

    private static String stripV(String tag) {
        return tag.startsWith("v") ? tag.substring(1) : tag;
    }

    private Path jarFor(String tag) {
        if (tag == null) return null;
        Path jar = VERSIONS.resolve(tag).resolve("NebulaRPG-" + stripV(tag) + ".jar");
        return Files.exists(jar) ? jar : null;
    }

    private String installedTagFor(Instance inst) {
        if (inst == null || inst.version == null) return null;
        return jarFor(inst.version) != null ? inst.version : null;
    }

    private Properties loadConfig() {
        Properties props = new Properties();
        if (Files.exists(CONFIG)) {
            try (var in = Files.newInputStream(CONFIG)) {
                props.load(in);
            } catch (IOException ignored) {
            }
        }
        if (!props.containsKey("repo")) props.setProperty("repo", DEFAULT_REPO);
        return props;
    }

    private void saveLastInstance(String id) {
        Properties props = loadConfig();
        props.setProperty("lastInstance", id);
        try {
            Files.createDirectories(BASE);
            try (var out = Files.newOutputStream(CONFIG)) {
                props.store(out, "NebulaRPG launcher settings");
            }
        } catch (IOException ignored) {
        }
    }

    private String repo() {
        return loadConfig().getProperty("repo", DEFAULT_REPO);
    }

    private static Font uiFont(int style, int size) {
        return new Font("Segoe UI", style, size);
    }

    private static BufferedImage drawLogo(int size) {
        BufferedImage img = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        int s = size / 4;
        // Original blocky icon: green top, brown body.
        g.setColor(new Color(0x5fae3c));
        g.fillRect(0, 0, size, size / 2);
        g.setColor(new Color(0x4b8c2f));
        g.fillRect(0, size / 4, size / 2, size / 4);
        g.fillRect(size / 2, 0, size / 2, s);
        g.setColor(new Color(0x8a5a3a));
        g.fillRect(0, size / 2, size, size / 2);
        g.setColor(new Color(0x744a2f));
        g.fillRect(s, size / 2 + s, s, s);
        g.fillRect(size / 2 + s / 2, size / 2 + s / 2, s, s);
        g.dispose();
        return img;
    }

    // -------------------------------------------------------- UI widgets

    static final class RoundedButton extends JButton {
        private final Color bg;
        private final Color hover;
        private boolean over;

        RoundedButton(String text, Color bg, Color fg, Color hover) {
            super(text);
            this.bg = bg;
            this.hover = hover;
            setForeground(fg);
            setFont(uiFont(Font.BOLD, 13));
            setContentAreaFilled(false);
            setFocusPainted(false);
            setBorderPainted(false);
            setOpaque(false);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setBorder(new EmptyBorder(9, 16, 9, 16));
            addMouseListener(new MouseAdapter() {
                @Override
                public void mouseEntered(MouseEvent e) {
                    over = true;
                    repaint();
                }

                @Override
                public void mouseExited(MouseEvent e) {
                    over = false;
                    repaint();
                }
            });
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            Color fill = isEnabled() ? (over ? hover : bg) : new Color(0x2a2f39);
            g2.setColor(fill);
            g2.fill(new RoundRectangle2D.Float(0, 0, getWidth(), getHeight(), 10, 10));
            g2.dispose();
            super.paintComponent(g);
        }
    }

    static final class GearButton extends JButton {
        private boolean over;

        GearButton() {
            setContentAreaFilled(false);
            setFocusPainted(false);
            setBorderPainted(false);
            setOpaque(false);
            setPreferredSize(new Dimension(42, 38));
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            addMouseListener(new MouseAdapter() {
                @Override
                public void mouseEntered(MouseEvent e) {
                    over = true;
                    repaint();
                }

                @Override
                public void mouseExited(MouseEvent e) {
                    over = false;
                    repaint();
                }
            });
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            if (over) {
                g2.setColor(BTN_HOVER);
                g2.fillRoundRect(0, 0, getWidth(), getHeight(), 10, 10);
            }
            int cx = getWidth() / 2;
            int cy = getHeight() / 2;
            g2.setColor(new Color(0xc4c9d2));
            for (int i = 0; i < 8; i++) {
                java.awt.geom.AffineTransform old = g2.getTransform();
                g2.rotate(i * Math.PI / 4, cx, cy);
                g2.fillRect(cx - 2, cy - 11, 4, 5);
                g2.setTransform(old);
            }
            g2.fillOval(cx - 8, cy - 8, 16, 16);
            g2.setColor(CARD);
            g2.fillOval(cx - 3, cy - 3, 6, 6);
            g2.dispose();
        }
    }

    static final class WindowButton extends JButton {
        private final boolean close;
        private boolean over;

        WindowButton(boolean close) {
            this.close = close;
            setContentAreaFilled(false);
            setFocusPainted(false);
            setBorderPainted(false);
            setOpaque(false);
            setPreferredSize(new Dimension(42, 30));
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            addMouseListener(new MouseAdapter() {
                @Override
                public void mouseEntered(MouseEvent e) {
                    over = true;
                    repaint();
                }

                @Override
                public void mouseExited(MouseEvent e) {
                    over = false;
                    repaint();
                }
            });
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            if (over) {
                g2.setColor(close ? new Color(0xc0392b) : new Color(0x2a2f39));
                g2.fillRoundRect(0, 0, getWidth(), getHeight(), 8, 8);
            }
            g2.setColor(close && over ? Color.WHITE : new Color(0xc4c9d2));
            g2.setStroke(new BasicStroke(1.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            int cx = getWidth() / 2;
            int cy = getHeight() / 2;
            if (close) {
                g2.drawLine(cx - 5, cy - 5, cx + 5, cy + 5);
                g2.drawLine(cx + 5, cy - 5, cx - 5, cy + 5);
            } else {
                g2.drawLine(cx - 6, cy, cx + 6, cy);
            }
            g2.dispose();
        }
    }

    static final class Pill extends JComponent {
        private String text;
        private Color bg;
        private Color fg;

        Pill(String text, Color bg, Color fg) {
            this.text = text;
            this.bg = bg;
            this.fg = fg;
            setFont(uiFont(Font.BOLD, 11));
            setOpaque(false);
        }

        void set(String text, Color bg, Color fg) {
            this.text = text;
            this.bg = bg;
            this.fg = fg;
            revalidate();
            repaint();
        }

        @Override
        public Dimension getPreferredSize() {
            FontMetrics fm = getFontMetrics(getFont());
            return new Dimension(fm.stringWidth(text) + 18, fm.getHeight() + 6);
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(bg);
            g2.fillRoundRect(0, 0, getWidth(), getHeight(), 999, 999);
            g2.setColor(fg);
            g2.setFont(getFont());
            FontMetrics fm = g2.getFontMetrics();
            int tx = (getWidth() - fm.stringWidth(text)) / 2;
            int ty = (getHeight() - fm.getHeight()) / 2 + fm.getAscent();
            g2.drawString(text, tx, ty);
            g2.dispose();
        }
    }

    static final class RoundedPanel extends JPanel {
        RoundedPanel(LayoutManager lm) {
            super(lm);
            setOpaque(false);
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(CARD);
            g2.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 12, 12);
            g2.setColor(BORDER);
            g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 12, 12);
            g2.dispose();
            super.paintComponent(g);
        }
    }

    /** Original procedural key art drawn in code. No external assets. */
    static final class Banner extends JComponent {
        Banner() {
            setPreferredSize(new Dimension(0, 220));
            setOpaque(true);
        }

        @Override
        protected void paintComponent(Graphics g) {
            int w = getWidth();
            int h = getHeight();
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

            // Sunset sky
            LinearGradientPaint sky = new LinearGradientPaint(0, 0, 0, h,
                    new float[]{0f, 0.45f, 0.75f, 1f},
                    new Color[]{new Color(0x101d33), new Color(0x3a4e6e), new Color(0xd98a54), new Color(0xf3c078)});
            g2.setPaint(sky);
            g2.fillRect(0, 0, w, h);

            // Blocky sun in the upper sky
            g2.setColor(new Color(0xffe2a8, true));
            g2.fillRect((int) (w * 0.78), (int) (h * 0.14), 34, 34);
            g2.setColor(new Color(0xfff3d0, true));
            g2.fillRect((int) (w * 0.78) + 8, (int) (h * 0.14) + 8, 18, 18);

            // Distant blocky hills
            drawHills(g2, w, h, 0.72f, 16, new Color(0x4a4f6a), 0.021, 0.057, 30, 54, 1.3);
            drawHills(g2, w, h, 0.80f, 14, new Color(0x33575a), 0.017, 0.049, 36, 62, 2.1);

            // Mid blocky trees
            drawTree(g2, (int) (w * 0.08), (int) (h * 0.84), 10, new Color(0x27503f), new Color(0x1b332c));
            drawTree(g2, (int) (w * 0.22), (int) (h * 0.86), 8, new Color(0x2d5c46), new Color(0x1b332c));
            drawTree(g2, (int) (w * 0.86), (int) (h * 0.86), 9, new Color(0x27503f), new Color(0x1b332c));

            // Near blocky ground
            drawHills(g2, w, h, 0.90f, 12, new Color(0x1e3b34), 0.013, 0.041, 34, 52, 0.4);

            // Darken bottom-left for text
            LinearGradientPaint shade = new LinearGradientPaint(0, 0, w * 0.6f, 0, new float[]{0f, 1f},
                    new Color[]{new Color(0, 0, 0, 150), new Color(0, 0, 0, 0)});
            g2.setPaint(shade);
            g2.fillRect(0, h - 90, w, 90);

            // Title
            g2.setFont(new Font("Segoe UI", Font.BOLD, 40));
            String title = "NEBULARPG";
            g2.setColor(new Color(0x0b0d11));
            g2.drawString(title, 25, h - 44);
            g2.setColor(Color.WHITE);
            g2.drawString(title, 23, h - 46);

            g2.setFont(new Font("Segoe UI", Font.PLAIN, 15));
            g2.setColor(new Color(0xf0e6d2));
            g2.drawString("A voxel sandbox adventure", 25, h - 20);
            g2.dispose();
        }

        private static void drawHills(Graphics2D g2, int w, int h, float baseY, int block,
                                      Color color, double f1, double f2, int amp, int base, double phase) {
            int y0 = (int) (h * baseY);
            g2.setColor(color);
            for (int x = 0; x < w; x += block) {
                int hgt = (int) (base + amp * 0.55 * Math.sin(x * f1 + phase)
                        + amp * 0.45 * Math.sin(x * f2 + phase * 2));
                int top = y0 - (hgt / block) * block;
                g2.fillRect(x, top, block, h - top);
            }
        }

        private static void drawTree(Graphics2D g2, int cx, int baseY, int block, Color canopy, Color trunk) {
            g2.setColor(trunk);
            g2.fillRect(cx - block / 2, baseY - block * 3, block, block * 4);
            g2.setColor(canopy);
            g2.fillRect(cx - block * 2, baseY - block * 5, block * 4, block * 2);
            g2.fillRect(cx - block * 3 / 2, baseY - block * 6, block * 3, block);
            g2.fillRect(cx - block, baseY - block * 4, block * 2, block);
        }
    }
}
