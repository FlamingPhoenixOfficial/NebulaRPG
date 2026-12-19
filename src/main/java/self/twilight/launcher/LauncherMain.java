package self.twilight.launcher;

import javax.imageio.ImageIO;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.*;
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
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.Comparator;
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

    private static final Path BASE = Path.of(System.getProperty("user.home"), ".nebulapg");
    private static final Path CONFIG = BASE.resolve("launcher.properties");
    private static final Path VERSIONS = BASE.resolve("versions");

    // Theme
    static final Color BG = new Color(0x11141b);
    static final Color BAR = new Color(0x171b23);
    static final Color SIDEBAR = new Color(0x141821);
    static final Color CARD = new Color(0x1a1f29);
    static final Color FIELD = new Color(0x12161e);
    static final Color BORDER = new Color(0x2a303c);
    static final Color TEXT = new Color(0xe9ebef);
    static final Color MUTED = new Color(0x8a919e);
    static final Color GREEN = new Color(0x2fbf7a);
    static final Color GREEN_HOVER = new Color(0x3ad58c);
    static final Color GREEN_FG = new Color(0x4ade80);
    static final Color AMBER = new Color(0xf5b84a);
    static final Color BLUE = new Color(0x5b6cf9);
    static final Color BLUE_HOVER = new Color(0x6d7cff);
    static final Color BTN = new Color(0x232935);
    static final Color BTN_HOVER = new Color(0x2f3746);
    static final Color RED = new Color(0xc95050);

    private final HttpClient http = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    private JFrame frame;
    private CardLayout viewCards;
    private JPanel viewPanel;
    private SideButton homeNav;
    private SideButton storeNav;
    private CreditsPill creditsPill;
    private RoundedButton accountButton;
    private JLabel versionLabel;

    // Home view
    private JPanel newsListPanel;
    private JLabel updateStatus;
    private ProgressBar progressBar;
    private RoundedButton installButton;
    private JLabel footerCaption;
    private JLabel footerDetail;
    private RoundedButton checkButton;
    private RoundedButton playButton;

    private final SupabaseAuth auth = new SupabaseAuth();
    private SupabaseAuth.Session session;
    private long credits = 0;

    private static final int R_N = 1;
    private static final int R_S = 2;
    private static final int R_W = 4;
    private static final int R_E = 8;
    private static final int MIN_WIDTH = 820;
    private static final int MIN_HEIGHT = 560;

    private Rectangle normalBounds;
    private boolean maximized;

    private String latestTag = null;
    private String latestAssetUrl = null;
    private long latestSize = -1;
    private boolean busy = false;
    private boolean downloading = false;
    private double progress = 0;
    private String downloadInfo = "";

    public static void main(String[] args) {
        System.setProperty("awt.useSystemAAFontSettings", "on");
        System.setProperty("swing.aatext", "true");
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
        } catch (IOException ignored) {
        }
        pruneOldVersions();
        restoreSession();
        startSessionRefresher();

        // Small dark fonts for the Swing dialogs (confirm boxes, tooltips).
        UIManager.put("Label.font", uiFont(Font.PLAIN, 12));
        UIManager.put("Button.font", uiFont(Font.BOLD, 12));
        UIManager.put("OptionPane.messageFont", uiFont(Font.PLAIN, 12));
        UIManager.put("OptionPane.buttonFont", uiFont(Font.BOLD, 12));
        UIManager.put("ToolTip.font", uiFont(Font.PLAIN, 11));
        UIManager.put("ToolTip.background", new Color(0x222834));
        UIManager.put("ToolTip.foreground", TEXT);
        UIManager.put("ToolTip.border", BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(BORDER), new EmptyBorder(4, 8, 4, 8)));

        frame = new JFrame("NebulaRPG Launcher");
        frame.setUndecorated(true);
        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        frame.setResizable(true);
        frame.setMinimumSize(new Dimension(820, 560));
        frame.setIconImage(loadLogo(64));

        JPanel root = new JPanel(new BorderLayout());
        root.setBackground(BG);
        root.setBorder(BorderFactory.createLineBorder(BORDER));
        root.add(buildTitleBar(), BorderLayout.NORTH);

        viewCards = new CardLayout();
        viewPanel = new JPanel(viewCards);
        viewPanel.setBackground(BG);
        viewPanel.add(buildHome(), "home");
        viewPanel.add(buildWebstore(), "webstore");

        JPanel inner = new JPanel(new BorderLayout());
        inner.setBackground(BG);
        inner.add(buildSidebar(), BorderLayout.WEST);
        inner.add(viewPanel, BorderLayout.CENTER);

        JPanel body = new JPanel(new BorderLayout());
        body.setBackground(BG);
        body.add(new ResizeHandle(R_W), BorderLayout.WEST);
        body.add(inner, BorderLayout.CENTER);
        body.add(new ResizeHandle(R_E), BorderLayout.EAST);
        body.add(new ResizeHandle(R_S), BorderLayout.SOUTH);
        root.add(body, BorderLayout.CENTER);

        frame.setContentPane(root);
        frame.pack();
        frame.setSize(920, 680);
        frame.setLocationRelativeTo(null);

        frame.setVisible(true);
        refresh();
        checkForUpdates(true);
        loadNews();
    }

    /** Resizes the frame from a drag on one or more window edges. */
    private void applyResize(Rectangle start, int edges, int dx, int dy) {
        int x = start.x;
        int y = start.y;
        int w = start.width;
        int h = start.height;
        if ((edges & R_N) != 0) {
            int move = Math.min(dy, h - MIN_HEIGHT);
            y = start.y + move;
            h = start.height - move;
        }
        if ((edges & R_S) != 0) {
            h = Math.max(MIN_HEIGHT, start.height + dy);
        }
        if ((edges & R_W) != 0) {
            int move = Math.min(dx, w - MIN_WIDTH);
            x = start.x + move;
            w = start.width - move;
        }
        if ((edges & R_E) != 0) {
            w = Math.max(MIN_WIDTH, start.width + dx);
        }
        frame.setBounds(x, y, w, h);
    }

    private void toggleMaximize() {
        if (!maximized) {
            normalBounds = frame.getBounds();
            frame.setBounds(GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds());
            maximized = true;
        } else {
            if (normalBounds != null) frame.setBounds(normalBounds);
            maximized = false;
        }
    }

    /** Invisible drag strip on a window edge for resizing the undecorated frame. */
    private final class ResizeHandle extends JPanel {
        private final int edges;
        private Rectangle start;
        private Point press;

        ResizeHandle(int edges) {
            this.edges = edges;
            setBackground(BG);
            int t = 4;
            if ((edges & (R_W | R_E)) != 0) {
                setPreferredSize(new Dimension(t, 0));
                setCursor(Cursor.getPredefinedCursor(Cursor.E_RESIZE_CURSOR));
            } else {
                setPreferredSize(new Dimension(0, t));
                setCursor(Cursor.getPredefinedCursor(Cursor.S_RESIZE_CURSOR));
            }
            addMouseListener(new MouseAdapter() {
                @Override
                public void mousePressed(MouseEvent e) {
                    press = e.getLocationOnScreen();
                    start = frame.getBounds();
                }

                @Override
                public void mouseReleased(MouseEvent e) {
                    press = null;
                    start = null;
                }
            });
            addMouseMotionListener(new MouseAdapter() {
                @Override
                public void mouseDragged(MouseEvent e) {
                    if (press == null || start == null) return;
                    Point cur = e.getLocationOnScreen();
                    applyResize(start, edges, cur.x - press.x, cur.y - press.y);
                }
            });
        }
    }

    private JPanel buildTitleBar() {
        JPanel bar = new JPanel(new BorderLayout());
        bar.setBackground(BAR);
        bar.setPreferredSize(new Dimension(0, 48));
        bar.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, BORDER),
                new EmptyBorder(0, 14, 0, 8)));

        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        left.setOpaque(false);
        JLabel icon = new JLabel(new ImageIcon(loadLogo(22)));
        JLabel title = new JLabel("NebulaRPG Launcher");
        title.setFont(displayFont(Font.BOLD, 14.5f));
        title.setForeground(TEXT);
        versionLabel = new JLabel("v" + version());
        versionLabel.setFont(uiFont(Font.BOLD, 11));
        versionLabel.setForeground(new Color(0xc4c9d2));
        versionLabel.setOpaque(true);
        versionLabel.setBackground(new Color(0x2a303c));
        versionLabel.setBorder(new EmptyBorder(3, 9, 3, 9));
        left.add(icon);
        left.add(title);
        left.add(versionLabel);
        // Center the left row vertically in the 48px bar.
        left.setBorder(new EmptyBorder(8, 0, 8, 0));

        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 7));
        right.setOpaque(false);
        creditsPill = new CreditsPill();
        accountButton = new RoundedButton("Sign in", BTN, TEXT, BTN_HOVER);
        accountButton.setFont(uiFont(Font.BOLD, 12));
        accountButton.setBorder(new EmptyBorder(7, 12, 7, 12));
        accountButton.setToolTipText("Sign in or create an account");
        accountButton.addActionListener(e -> accountDialog());
        WindowButton min = new WindowButton(WindowButton.MIN);
        min.addActionListener(e -> frame.setState(Frame.ICONIFIED));
        WindowButton max = new WindowButton(WindowButton.MAX);
        max.setToolTipText("Maximize or restore");
        max.addActionListener(e -> toggleMaximize());
        WindowButton close = new WindowButton(WindowButton.CLOSE);
        close.addActionListener(e -> System.exit(0));
        right.add(creditsPill);
        right.add(accountButton);
        right.add(min);
        right.add(max);
        right.add(close);

        bar.add(left, BorderLayout.WEST);
        bar.add(right, BorderLayout.EAST);

        bar.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && SwingUtilities.isLeftMouseButton(e)) toggleMaximize();
            }
        });

        MouseAdapter drag = new MouseAdapter() {
            private Point press;
            private int edges;
            private Rectangle start;

            @Override
            public void mousePressed(MouseEvent e) {
                press = e.getLocationOnScreen();
                Point p = SwingUtilities.convertPoint((Component) e.getSource(), e.getPoint(), bar);
                edges = 0;
                if (p.y <= 5) {
                    edges = R_N;
                    if (p.x <= 8) edges |= R_W;
                    if (p.x >= bar.getWidth() - 8) edges |= R_E;
                }
                start = frame.getBounds();
            }

            @Override
            public void mouseDragged(MouseEvent e) {
                if (press == null || start == null) return;
                Point cur = e.getLocationOnScreen();
                int dx = cur.x - press.x;
                int dy = cur.y - press.y;
                if (edges != 0) {
                    applyResize(start, edges, dx, dy);
                    return;
                }
                if (maximized) return;
                frame.setLocation(start.x + dx, start.y + dy);
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                press = null;
                start = null;
                edges = 0;
            }
        };
        for (Component c : new Component[]{bar, left, title, icon, versionLabel}) {
            c.addMouseListener(drag);
            c.addMouseMotionListener(drag);
        }
        return bar;
    }

    private JPanel buildSidebar() {
        JPanel side = new JPanel();
        side.setBackground(SIDEBAR);
        side.setLayout(new BoxLayout(side, BoxLayout.Y_AXIS));
        side.setPreferredSize(new Dimension(62, 0));
        side.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 0, 1, BORDER),
                new EmptyBorder(12, 7, 12, 7)));

        homeNav = new SideButton(IconKind.HOME, "Home");
        homeNav.setActive(true);
        homeNav.addActionListener(e -> selectView("home"));
        storeNav = new SideButton(IconKind.CART, "Webstore");
        storeNav.addActionListener(e -> selectView("webstore"));

        SideButton settings = new SideButton(IconKind.GEAR, null);
        settings.setToolTipText("Settings");
        settings.addActionListener(e -> settingsDialog());
        SideButton account = new SideButton(IconKind.PERSON, null);
        account.setToolTipText("Account");
        account.addActionListener(e -> accountDialog());

        side.add(homeNav);
        side.add(Box.createVerticalStrut(6));
        side.add(storeNav);
        side.add(Box.createVerticalGlue());
        side.add(settings);
        side.add(Box.createVerticalStrut(6));
        side.add(account);
        return side;
    }

    private void selectView(String name) {
        viewCards.show(viewPanel, name);
        homeNav.setActive("home".equals(name));
        storeNav.setActive("webstore".equals(name));
    }

    private JPanel buildHome() {
        JPanel home = new JPanel(new BorderLayout());
        home.setBackground(BG);
        home.add(new Banner(), BorderLayout.NORTH);

        JPanel center = new JPanel(new BorderLayout());
        center.setBackground(BG);
        center.setBorder(new EmptyBorder(14, 16, 0, 16));
        center.add(buildNewsCard(), BorderLayout.CENTER);
        home.add(center, BorderLayout.CENTER);

        // The update card sits just above the footer bar and stays there when the window grows.
        JPanel bottom = new JPanel();
        bottom.setBackground(BG);
        bottom.setLayout(new BoxLayout(bottom, BoxLayout.Y_AXIS));
        JPanel updateWrap = new JPanel(new BorderLayout());
        updateWrap.setBackground(BG);
        updateWrap.setBorder(new EmptyBorder(12, 16, 0, 16));
        updateWrap.add(buildUpdateCard(), BorderLayout.CENTER);
        bottom.add(updateWrap);
        bottom.add(buildFooter());
        home.add(bottom, BorderLayout.SOUTH);
        return home;
    }

    private JPanel buildNewsCard() {
        RoundedPanel card = new RoundedPanel(new BorderLayout());
        card.setBorder(new EmptyBorder(12, 16, 10, 16));

        JPanel header = new JPanel(new BorderLayout());
        header.setOpaque(false);
        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 7, 0));
        left.setOpaque(false);
        left.add(new NewsGlyph());
        JLabel heading = new JLabel("NEWS & UPDATES");
        heading.setFont(uiFont(Font.BOLD, 11));
        heading.setForeground(new Color(0xc4c9d2));
        left.add(heading);
        JLabel all = new JLabel("View All News  \u2192");
        all.setFont(uiFont(Font.BOLD, 11));
        all.setForeground(GREEN_FG);
        all.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        all.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                openUrl("https://github.com/" + repo() + "/blob/main/news.json");
            }
        });
        header.add(left, BorderLayout.WEST);
        header.add(all, BorderLayout.EAST);
        header.setBorder(new EmptyBorder(0, 0, 6, 0));
        card.add(header, BorderLayout.NORTH);

        newsListPanel = new JPanel();
        newsListPanel.setOpaque(false);
        newsListPanel.setLayout(new BoxLayout(newsListPanel, BoxLayout.Y_AXIS));
        addNewsRow(null, "Loading news...", "", null);
        card.add(newsListPanel, BorderLayout.CENTER);
        return card;
    }

    private JPanel buildUpdateCard() {
        RoundedPanel card = new RoundedPanel(new BorderLayout(12, 0));
        card.setBorder(new EmptyBorder(12, 16, 12, 14));

        JPanel left = new JPanel();
        left.setOpaque(false);
        left.setLayout(new BoxLayout(left, BoxLayout.Y_AXIS));
        updateStatus = new JLabel("Checking for updates...");
        updateStatus.setFont(uiFont(Font.PLAIN, 12));
        updateStatus.setForeground(new Color(0xd7dbe2));
        updateStatus.setAlignmentX(Component.LEFT_ALIGNMENT);
        progressBar = new ProgressBar();
        progressBar.setAlignmentX(Component.LEFT_ALIGNMENT);
        progressBar.setMaximumSize(new Dimension(Integer.MAX_VALUE, 14));
        progressBar.setPreferredSize(new Dimension(300, 14));
        left.add(updateStatus);
        left.add(Box.createVerticalStrut(8));
        left.add(progressBar);
        card.add(left, BorderLayout.CENTER);

        installButton = new RoundedButton("Download & Install", GREEN, Color.WHITE, GREEN_HOVER);
        installButton.setFont(uiFont(Font.BOLD, 12));
        installButton.setBorder(new EmptyBorder(8, 14, 8, 14));
        installButton.setVisible(false);
        installButton.addActionListener(e -> startInstall());
        JPanel east = new JPanel(new GridBagLayout());
        east.setOpaque(false);
        east.add(installButton);
        card.add(east, BorderLayout.EAST);
        return card;
    }

    private JPanel buildFooter() {
        FooterPanel footer = new FooterPanel(new BorderLayout(10, 0));
        footer.setBackground(BG);
        footer.setBorder(new EmptyBorder(10, 16, 12, 16));

        JPanel footLeft = new JPanel();
        footLeft.setOpaque(false);
        footLeft.setLayout(new BoxLayout(footLeft, BoxLayout.Y_AXIS));
        footerCaption = new JLabel("Sign in required");
        footerCaption.setFont(uiFont(Font.BOLD, 13));
        footerCaption.setForeground(TEXT);
        footerDetail = new JLabel("Sign in required \u00b7 Latest release: not checked");
        footerDetail.setFont(uiFont(Font.PLAIN, 11));
        footerDetail.setForeground(MUTED);
        footLeft.add(footerCaption);
        footLeft.add(Box.createVerticalStrut(4));
        footLeft.add(footerDetail);
        footer.add(footLeft, BorderLayout.WEST);

        JPanel footRight = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        footRight.setOpaque(false);
        checkButton = new RoundedButton("Check for updates", BTN, TEXT, BTN_HOVER);
        checkButton.addActionListener(e -> checkForUpdates(false));
        playButton = new RoundedButton("Sign in to Play", GREEN, Color.WHITE, GREEN_HOVER);
        playButton.setFont(uiFont(Font.BOLD, 14));
        playButton.addActionListener(e -> startInstall());
        footRight.add(checkButton);
        footRight.add(playButton);
        footer.add(footRight, BorderLayout.EAST);
        return footer;
    }

    private JPanel buildWebstore() {
        JPanel panel = new JPanel(new BorderLayout());
        panel.setBackground(BG);
        panel.setBorder(new EmptyBorder(18, 20, 16, 20));

        JPanel top = new JPanel();
        top.setOpaque(false);
        top.setLayout(new BoxLayout(top, BoxLayout.Y_AXIS));
        JLabel kicker = new JLabel("WEBSTORE");
        kicker.setFont(uiFont(Font.BOLD, 10));
        kicker.setForeground(GREEN_FG);
        kicker.setAlignmentX(Component.LEFT_ALIGNMENT);
        JLabel title = new JLabel("NebulaRPG Webstore");
        title.setFont(displayFont(Font.BOLD, 21));
        title.setForeground(TEXT);
        title.setAlignmentX(Component.LEFT_ALIGNMENT);
        JLabel sub = new JLabel("Cosmetics, ranks and bundles for your adventure.");
        sub.setFont(uiFont(Font.PLAIN, 12));
        sub.setForeground(MUTED);
        sub.setAlignmentX(Component.LEFT_ALIGNMENT);
        top.add(kicker);
        top.add(Box.createVerticalStrut(4));
        top.add(title);
        top.add(Box.createVerticalStrut(4));
        top.add(sub);
        panel.add(top, BorderLayout.NORTH);

        RoundedPanel empty = new RoundedPanel(new GridBagLayout());
        empty.setBorder(new EmptyBorder(24, 24, 24, 24));
        JPanel inner = new JPanel();
        inner.setOpaque(false);
        inner.setLayout(new BoxLayout(inner, BoxLayout.Y_AXIS));
        EmptyStoreIcon icon = new EmptyStoreIcon();
        icon.setAlignmentX(Component.CENTER_ALIGNMENT);
        JLabel heading = new JLabel("No items available right now.");
        heading.setFont(displayFont(Font.BOLD, 17));
        heading.setForeground(TEXT);
        heading.setAlignmentX(Component.CENTER_ALIGNMENT);
        JLabel hint = new JLabel("Check back later for new cosmetics, ranks and bundles.");
        hint.setFont(uiFont(Font.PLAIN, 12));
        hint.setForeground(MUTED);
        hint.setAlignmentX(Component.CENTER_ALIGNMENT);
        inner.add(icon);
        inner.add(Box.createVerticalStrut(12));
        inner.add(heading);
        inner.add(Box.createVerticalStrut(6));
        inner.add(hint);
        empty.add(inner);
        panel.add(empty, BorderLayout.CENTER);
        return panel;
    }

    // ------------------------------------------------------------ News

    private record NewsItem(String title, String date, String url) {
    }

    private void loadNews() {
        Thread t = new Thread(() -> {
            List<NewsItem> items = List.of();
            String error = null;
            try {
                String url = "https://raw.githubusercontent.com/" + repo() + "/main/news.json";
                HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                        .timeout(java.time.Duration.ofSeconds(12))
                        .header("User-Agent", "NebulaRPGLauncher")
                        .GET()
                        .build();
                HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                if (res.statusCode() == 200) {
                    items = parseNews(res.body());
                } else {
                    error = "GitHub returned " + res.statusCode();
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (Exception e) {
                error = e.getMessage();
            }
            final List<NewsItem> result = items;
            final String failure = error;
            SwingUtilities.invokeLater(() -> showNews(result, failure));
        }, "news-load");
        t.setDaemon(true);
        t.start();
    }

    private void showNews(List<NewsItem> items, String error) {
        if (newsListPanel == null) return;
        newsListPanel.removeAll();
        if (!items.isEmpty()) {
            int n = 0;
            for (NewsItem item : items) {
                if (n++ >= 5) break;
                addNewsRow(null, item.title, item.date, item.url);
            }
        } else {
            addNewsRow(null, "News is not available right now.", "", null);
        }
        if (error != null) {
            ServerLog.quiet("news", error);
        }
        newsListPanel.revalidate();
        newsListPanel.repaint();
    }

    private void addNewsRow(Component ignored, String title, String date, String url) {
        HoverRow row = new HoverRow(new BorderLayout(10, 0));
        row.setBorder(new EmptyBorder(7, 8, 7, 8));
        row.setAlignmentX(Component.LEFT_ALIGNMENT);
        row.add(new NewsThumb(newsListPanel.getComponentCount()), BorderLayout.WEST);
        JLabel t = new JLabel(title);
        t.setFont(uiFont(Font.PLAIN, 13));
        t.setForeground(TEXT);
        row.add(t, BorderLayout.CENTER);
        JLabel d = new JLabel(date);
        d.setFont(uiFont(Font.PLAIN, 11));
        d.setForeground(MUTED);
        row.add(d, BorderLayout.EAST);
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 46));
        row.setPreferredSize(new Dimension(300, 46));
        if (url != null && !url.isBlank()) {
            row.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            row.addMouseListener(new MouseAdapter() {
                @Override
                public void mouseClicked(MouseEvent e) {
                    openUrl(url);
                }
            });
        }
        newsListPanel.add(row);
    }

    private static List<NewsItem> parseNews(String json) {
        List<NewsItem> items = new ArrayList<>();
        for (String obj : jsonObjects(json)) {
            String title = jsonString(obj, "title");
            if (title == null || title.isBlank()) continue;
            String date = jsonString(obj, "date");
            String url = jsonString(obj, "url");
            items.add(new NewsItem(title, date == null ? "" : date, url == null ? "" : url));
        }
        return items;
    }

    /** Returns the top-level { ... } object texts of a JSON array. */
    private static List<String> jsonObjects(String json) {
        List<String> out = new ArrayList<>();
        if (json == null) return out;
        int start = -1;
        int depth = 0;
        boolean inString = false;
        boolean escape = false;
        for (int i = 0; i < json.length(); i++) {
            char c = json.charAt(i);
            if (inString) {
                if (escape) escape = false;
                else if (c == '\\') escape = true;
                else if (c == '"') inString = false;
                continue;
            }
            if (c == '"') {
                inString = true;
            } else if (c == '{') {
                if (depth == 0) start = i;
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0 && start >= 0) {
                    out.add(json.substring(start, i + 1));
                    start = -1;
                }
            }
        }
        return out;
    }

    /** Reads a string field from a flat JSON object. Scans by hand to avoid regex stack issues. */
    private static String jsonString(String json, String key) {
        if (json == null) return null;
        String needle = "\"" + key + "\"";
        int from = 0;
        while (true) {
            int i = json.indexOf(needle, from);
            if (i < 0) return null;
            from = i + needle.length();
            int p = from;
            while (p < json.length() && Character.isWhitespace(json.charAt(p))) p++;
            if (p >= json.length() || json.charAt(p) != ':') continue;
            p++;
            while (p < json.length() && Character.isWhitespace(json.charAt(p))) p++;
            if (p >= json.length() || json.charAt(p) != '"') continue;
            StringBuilder b = new StringBuilder();
            for (int j = p + 1; j < json.length(); j++) {
                char c = json.charAt(j);
                if (c == '"') return b.toString();
                if (c != '\\') {
                    b.append(c);
                    continue;
                }
                if (j + 1 >= json.length()) return null;
                char n = json.charAt(++j);
                switch (n) {
                    case '"' -> b.append('"');
                    case '\\' -> b.append('\\');
                    case '/' -> b.append('/');
                    case 'b' -> b.append('\b');
                    case 'f' -> b.append('\f');
                    case 'n' -> b.append('\n');
                    case 'r' -> b.append('\r');
                    case 't' -> b.append('\t');
                    case 'u' -> {
                        if (j + 4 >= json.length()) return null;
                        try {
                            b.append((char) Integer.parseInt(json.substring(j + 1, j + 5), 16));
                            j += 4;
                        } catch (NumberFormatException e) {
                            return null;
                        }
                    }
                    default -> {
                        return null;
                    }
                }
            }
            return null;
        }
    }

    private void openUrl(String url) {
        try {
            Desktop.getDesktop().browse(URI.create(url));
        } catch (Exception e) {
            setStatus("Could not open the link.");
        }
    }

    // ------------------------------------------------------------ State/UI

    private void refresh() {
        String installed = installedTag();
        String plain = installed == null ? null : stripV(installed);
        boolean loggedIn = session != null;

        if (creditsPill != null) {
            creditsPill.setCredits(loggedIn ? credits : 0, loggedIn);
        }
        if (accountButton != null) {
            accountButton.setText(loggedIn ? shortEmail(session.email) : "Sign in");
            accountButton.setToolTipText(loggedIn ? "Signed in as " + session.email : "Sign in or create an account");
        }
        if (versionLabel != null) versionLabel.setText("v" + version());

        boolean updateAvailable = latestTag != null && (installed == null || !installed.equals(latestTag));
        boolean upToDate = latestTag != null && latestTag.equals(installed);

        // Update card
        if (downloading) {
            updateStatus.setText(downloadInfo);
            progressBar.setFraction(progress);
            progressBar.setText(Math.round(progress * 100) + "%");
            installButton.setVisible(false);
        } else if (busy) {
            updateStatus.setText("Checking for updates...");
            progressBar.setFraction(0);
            progressBar.setText("");
            installButton.setVisible(false);
        } else if (updateAvailable) {
            updateStatus.setText("Update available: " + latestTag
                    + (latestSize > 0 ? "  \u00b7  " + formatBytes(latestSize) : ""));
            progressBar.setFraction(0);
            progressBar.setText("");
            installButton.setVisible(true);
            installButton.setText("Download & Install");
            installButton.setEnabled(true);
        } else if (upToDate) {
            updateStatus.setText("NebulaRPG " + plain + " is up to date.");
            progressBar.setFraction(1);
            progressBar.setText("");
            installButton.setVisible(false);
        } else if (latestTag == null) {
            updateStatus.setText("Could not check for updates. Press Check for updates.");
            progressBar.setFraction(0);
            progressBar.setText("");
            installButton.setVisible(false);
        }

        // Footer status
        if (!loggedIn) {
            footerCaption.setText("Sign in required");
        } else if (updateAvailable) {
            footerCaption.setText(installed == null ? "Not installed" : "Update available");
        } else if (installed != null) {
            footerCaption.setText("Ready to play");
        } else {
            footerCaption.setText("Not installed");
        }
        footerDetail.setText("Latest release: " + (latestTag == null ? "not checked" : latestTag)
                + "  \u00b7  Installed: " + (plain == null ? "none" : plain));

        // Main button
        checkButton.setEnabled(!busy && !downloading);
        if (downloading) {
            playButton.setText("Downloading...");
            playButton.setEnabled(false);
        } else if (!loggedIn) {
            playButton.setText("Sign in to Play");
            playButton.setEnabled(true);
        } else if (updateAvailable) {
            playButton.setText("Download & Install");
            playButton.setEnabled(!busy);
        } else if (installed != null) {
            playButton.setText("Play");
            playButton.setEnabled(!busy);
        } else {
            playButton.setText("Play");
            playButton.setEnabled(false);
        }

        if (frame != null) {
            frame.revalidate();
            frame.repaint();
        }
    }

    private void setStatus(String text) {
        SwingUtilities.invokeLater(() -> {
            ServerLog.quiet("launcher", text);
            if (footerDetail != null && !downloading && !busy) {
                // Footer detail stays version info; show short-lived status in update card only when idle.
                if (latestTag != null) refresh();
            }
        });
    }

    // ------------------------------------------------------------- Actions

    private void checkForUpdates(boolean auto) {
        if (busy || downloading) return;
        busy = true;
        refresh();
        Thread t = new Thread(() -> {
            try {
                Release release = fetchLatestRelease();
                SwingUtilities.invokeLater(() -> {
                    latestTag = release.tag;
                    latestAssetUrl = release.downloadUrl;
                    latestSize = release.size;
                    busy = false;
                    refresh();
                });
            } catch (Exception e) {
                SwingUtilities.invokeLater(() -> {
                    busy = false;
                    if (latestTag == null) latestTag = null;
                    ServerLog.quiet("update-check", String.valueOf(e.getMessage()));
                    refresh();
                });
            }
        }, "release-check");
        t.setDaemon(true);
        t.start();
    }

    /** Downloads and installs an update, or starts the game when it is already up to date. */
    private void startInstall() {
        if (busy || downloading) return;
        if (session == null) {
            accountDialog();
            return;
        }
        String tag = latestTag;
        String installed = installedTag();

        if (tag != null && !tag.equals(installed)) {
            String url = latestAssetUrl;
            if (url == null) return;
            downloading = true;
            progress = 0;
            downloadInfo = "Downloading " + tag + "...";
            refresh();
            Thread t = new Thread(() -> {
                Path tmp = null;
                try {
                    Path dir = VERSIONS.resolve(tag);
                    Files.createDirectories(dir);
                    String v = stripV(tag);
                    Path jar = dir.resolve("NebulaRPG-" + v + ".jar");
                    tmp = dir.resolve("NebulaRPG-" + v + ".jar.part");
                    final long[] lastPaint = {0};
                    long startNanos = System.nanoTime();
                    final long[] lastBytes = {0};
                    downloadWithProgress(url, tmp, (read, total) -> {
                        long now = System.currentTimeMillis();
                        if (now - lastPaint[0] < 100 && (total <= 0 || read < total)) return;
                        lastPaint[0] = now;
                        long elapsedNs = Math.max(1, System.nanoTime() - startNanos);
                        double secs = elapsedNs / 1e9;
                        double mbps = (read / 1048576.0) / secs;
                        double frac = total > 0 ? (double) read / total : 0;
                        long eta = -1;
                        if (total > 0 && read > 0) {
                            double rate = read / secs;
                            eta = rate > 0 ? Math.round((total - read) / rate) : -1;
                        }
                        final double f = frac;
                        final String info;
                        if (total > 0) {
                            info = "Downloading " + tag + "  \u00b7  " + Math.round(f * 100) + "%  \u00b7  "
                                    + String.format(Locale.US, "%.1f", mbps) + " MB/s"
                                    + (eta >= 0 ? "  \u00b7  ETA " + eta + "s" : "");
                        } else {
                            info = "Downloading " + tag + "  \u00b7  "
                                    + String.format(Locale.US, "%.1f", read / 1048576.0) + " MB";
                        }
                        SwingUtilities.invokeLater(() -> {
                            progress = f;
                            downloadInfo = info;
                            refresh();
                        });
                    });
                    Files.move(tmp, jar, StandardCopyOption.REPLACE_EXISTING);
                    removeOtherVersions(tag);
                    SwingUtilities.invokeLater(() -> {
                        downloading = false;
                        progress = 1;
                        refresh();
                        if (latestTag != null && latestTag.equals(installedTag())) {
                            updateStatus.setText("Installed " + latestTag + ". Press Play to start.");
                        }
                    });
                } catch (Exception e) {
                    if (tmp != null) {
                        try {
                            Files.deleteIfExists(tmp);
                        } catch (IOException ignored) {
                        }
                    }
                    SwingUtilities.invokeLater(() -> {
                        downloading = false;
                        updateStatus.setText("<html>Download failed: " + escapeHtml(String.valueOf(e.getMessage()))
                                + "</html>");
                        refresh();
                        updateStatus.setText("<html>Download failed: " + escapeHtml(String.valueOf(e.getMessage()))
                                + "</html>");
                    });
                }
            }, "download");
            t.setDaemon(true);
            t.start();
            return;
        }

        Path jar = jarFor(installed);
        if (jar == null) {
            return;
        }
        launch(jar, installed);
    }

    private void launch(Path jar, String tag) {
        try {
            Path java = Path.of(System.getProperty("java.home"), "bin", "java.exe");
            if (!Files.exists(java)) java = Path.of(System.getProperty("java.home"), "bin", "java");

            List<String> cmd = new ArrayList<>();
            cmd.add(java.toString());
            cmd.add("-jar");
            cmd.add(jar.toString());

            ProcessBuilder pb = new ProcessBuilder(cmd);
            pb.directory(BASE.toFile());
            pb.inheritIO();
            // Let the game check the signed-in account's role for admin-only options.
            if (session != null && session.accessToken != null && session.userId != null) {
                pb.environment().put("NEBULAPG_ACCESS_TOKEN", session.accessToken);
                pb.environment().put("NEBULAPG_USER_ID", session.userId);
            }
            pb.start();
        } catch (IOException e) {
            setStatus("Could not start game: " + e.getMessage());
        }
    }

    private interface ProgressListener {
        void update(long read, long total);
    }

    private void downloadWithProgress(String url, Path target, ProgressListener listener)
            throws IOException, InterruptedException {
        HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                .header("Accept", "application/octet-stream")
                .header("X-GitHub-Api-Version", "2022-11-28")
                .header("User-Agent", "NebulaRPGLauncher")
                .GET()
                .build();
        HttpResponse<InputStream> res = http.send(req, HttpResponse.BodyHandlers.ofInputStream());
        if (res.statusCode() != 200) {
            try (InputStream in = res.body()) {
                throw new IOException("GitHub returned " + res.statusCode()
                        + describe(new String(in.readAllBytes(), StandardCharsets.UTF_8)));
            }
        }
        long total = res.headers().firstValueAsLong("Content-Length").orElse(-1L);
        try (InputStream in = res.body();
             java.io.OutputStream out = Files.newOutputStream(target)) {
            byte[] buf = new byte[16384];
            long read = 0;
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                read += n;
                listener.update(read, total);
            }
        }
    }

    // ------------------------------------------------------------- Account

    private static String shortEmail(String email) {
        if (email == null) return "Account";
        return email.length() <= 24 ? email : email.substring(0, 22) + "\u2026";
    }

    private void loadCreditsAsync(SupabaseAuth.Session target) {
        Thread t = new Thread(() -> {
            long value;
            try {
                value = auth.fetchCredits(target);
            } catch (Exception e) {
                value = 0;
            }
            final long v = value;
            SwingUtilities.invokeLater(() -> {
                if (session == target) {
                    credits = v;
                    refresh();
                }
            });
        }, "credits-load");
        t.setDaemon(true);
        t.start();
    }

    private void signedIn(SupabaseAuth.Session fresh) {
        session = fresh;
        credits = 0;
        auth.storeRefreshToken(fresh.refreshToken);
        refresh();
        loadCreditsAsync(fresh);
    }

    private void signedOut() {
        session = null;
        credits = 0;
        auth.clearStoredSession();
        refresh();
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
                SwingUtilities.invokeLater(() -> signedIn(fresh));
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
                    SwingUtilities.invokeLater(() -> signedIn(fresh));
                } catch (Exception ex) {
                    SwingUtilities.invokeLater(this::signedOut);
                }
            }, "session-refresh");
            t.setDaemon(true);
            t.start();
        });
        timer.setRepeats(true);
        timer.start();
    }

    private record DialogParts(JDialog dialog, JPanel body, JLabel header) {
    }

    private DialogParts createDialog(String headerTitle) {
        JDialog dialog = new JDialog(frame, headerTitle, true);
        dialog.setUndecorated(true);
        JPanel root = new JPanel(new BorderLayout());
        root.setBackground(CARD);
        root.setBorder(BorderFactory.createLineBorder(BORDER));

        JPanel head = new JPanel(new BorderLayout());
        head.setBackground(BAR);
        head.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, BORDER),
                new EmptyBorder(9, 14, 9, 8)));
        JLabel t = new JLabel(headerTitle);
        t.setFont(uiFont(Font.BOLD, 12));
        t.setForeground(new Color(0xc4c9d2));
        WindowButton x = new WindowButton(WindowButton.CLOSE);
        x.setPreferredSize(new Dimension(28, 24));
        x.addActionListener(e -> dialog.dispose());
        head.add(t, BorderLayout.WEST);
        head.add(x, BorderLayout.EAST);

        JPanel body = new JPanel();
        body.setBackground(CARD);
        body.setLayout(new BoxLayout(body, BoxLayout.Y_AXIS));
        body.setBorder(new EmptyBorder(18, 20, 18, 20));

        root.add(head, BorderLayout.NORTH);
        root.add(body, BorderLayout.CENTER);
        dialog.setContentPane(root);
        return new DialogParts(dialog, body, t);
    }

    private void accountDialog() {
        if (session != null) {
            showSignedInDialog();
        } else {
            showAuthDialog();
        }
    }

    private void showSignedInDialog() {
        SupabaseAuth.Session current = session;
        DialogParts parts = createDialog("NebulaRPG Account \u2014 Signed in");
        JDialog dialog = parts.dialog;
        JPanel content = parts.body;

        content.add(dialogHeading("Signed in"));
        content.add(Box.createVerticalStrut(10));
        content.add(infoLabel("Email: " + current.email));
        content.add(infoLabel("User ID: " + current.userId));
        content.add(Box.createVerticalStrut(14));

        JLabel deleteMsg = new JLabel(" ");
        deleteMsg.setFont(uiFont(Font.PLAIN, 12));
        deleteMsg.setForeground(AMBER);
        deleteMsg.setAlignmentX(Component.LEFT_ALIGNMENT);
        content.add(deleteMsg);
        content.add(Box.createVerticalStrut(8));

        RoundedButton delete = new RoundedButton("Delete account", new Color(0x3a2226), new Color(0xff9a90), new Color(0x4c2b30));
        RoundedButton signOut = new RoundedButton("Sign out", BTN, TEXT, BTN_HOVER);
        RoundedButton close = new RoundedButton("Close", GREEN, Color.WHITE, GREEN_HOVER);

        signOut.addActionListener(e -> {
            signOut.setEnabled(false);
            Thread t = new Thread(() -> {
                auth.signOut(current);
                SwingUtilities.invokeLater(() -> {
                    signedOut();
                    dialog.dispose();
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
                    SwingUtilities.invokeLater(() -> {
                        signedOut();
                        dialog.dispose();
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
        content.add(buttonRow(null, delete, signOut, close));

        dialog.pack();
        dialog.setLocationRelativeTo(frame);
        dialog.setVisible(true);
    }

    private void showDeleteError(JLabel msgLabel, String msg, RoundedButton delete, RoundedButton signOut, RoundedButton close) {
        SwingUtilities.invokeLater(() -> {
            msgLabel.setForeground(AMBER);
            msgLabel.setText("<html>" + escapeHtml(msg) + "</html>");
            delete.setEnabled(true);
            signOut.setEnabled(true);
            close.setEnabled(true);
        });
    }

    private void showAuthDialog() {
        DialogParts parts = createDialog("NebulaRPG Account \u2014 Sign in");
        JDialog dialog = parts.dialog;
        JPanel content = parts.body;
        dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        final AtomicReference<DiscordOAuth.Pending> discordFlow = new AtomicReference<>();
        dialog.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosed(WindowEvent e) {
                DiscordOAuth.Pending flow = discordFlow.get();
                if (flow != null) flow.cancel();
            }
        });

        CardLayout cards = new CardLayout();
        // Size the dialog to the visible card only, so the sign-in form has no empty gap below.
        JPanel cardPanel = new JPanel(cards) {
            @Override
            public Dimension getPreferredSize() {
                for (Component c : getComponents()) {
                    if (c.isVisible()) return c.getPreferredSize();
                }
                return super.getPreferredSize();
            }
        };
        cardPanel.setOpaque(false);
        cardPanel.setAlignmentX(Component.LEFT_ALIGNMENT);
        content.add(cardPanel);

        final boolean[] resendWanted = {false};

        // Shared bits
        JLabel signInMsg = authMessage();
        JTextField signInEmail = textField();
        PasswordInput signInPassword = new PasswordInput();
        RoundedButton resend = linkButton("Resend confirmation email");
        resend.setVisible(false);
        RoundedButton forgot = linkButton("Forgot password?");
        RoundedButton toCreate = new RoundedButton("Create account", BTN, TEXT, BTN_HOVER);
        RoundedButton cancelIn = new RoundedButton("Cancel", BTN, TEXT, BTN_HOVER);
        RoundedButton signInBtn = new RoundedButton("Sign in", GREEN, Color.WHITE, GREEN_HOVER);
        SsoButton discordIn = new SsoButton(SsoButton.DISCORD);

        JLabel createMsg = authMessage();
        JTextField createEmail = textField();
        PasswordInput createPassword = new PasswordInput();
        PasswordInput createConfirm = new PasswordInput();
        StrengthBar strength = new StrengthBar();
        JLabel strengthHint = new JLabel("Use at least " + SupabaseAuth.MIN_PASSWORD_LENGTH + " characters.");
        strengthHint.setFont(uiFont(Font.PLAIN, 11));
        strengthHint.setForeground(MUTED);
        strengthHint.setAlignmentX(Component.LEFT_ALIGNMENT);
        RoundedButton toSignIn = new RoundedButton("Sign in", BTN, TEXT, BTN_HOVER);
        RoundedButton cancelCreate = new RoundedButton("Cancel", BTN, TEXT, BTN_HOVER);
        RoundedButton createBtn = new RoundedButton("Create account", GREEN, Color.WHITE, GREEN_HOVER);
        SsoButton discordCreate = new SsoButton(SsoButton.DISCORD);

        JLabel resetMsg = authMessage();
        JTextField resetEmail = textField();
        RoundedButton resetBack = new RoundedButton("Back to sign in", BTN, TEXT, BTN_HOVER);
        RoundedButton cancelReset = new RoundedButton("Cancel", BTN, TEXT, BTN_HOVER);
        RoundedButton resetBtn = new RoundedButton("Send reset email", GREEN, Color.WHITE, GREEN_HOVER);

        // ----- Sign in panel
        JPanel signIn = authPanel();
        signIn.add(dialogHeading("Sign in"));
        signIn.add(Box.createVerticalStrut(10));
        signIn.add(ssoRow(discordIn));
        signIn.add(Box.createVerticalStrut(8));
        signIn.add(orLabel());
        signIn.add(Box.createVerticalStrut(8));
        signIn.add(fieldLabel("Email"));
        signIn.add(Box.createVerticalStrut(5));
        signIn.add(signInEmail);
        signIn.add(Box.createVerticalStrut(10));
        signIn.add(fieldLabel("Password"));
        signIn.add(Box.createVerticalStrut(5));
        signIn.add(signInPassword);
        signIn.add(Box.createVerticalStrut(6));
        JPanel links = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        links.setOpaque(false);
        links.setAlignmentX(Component.LEFT_ALIGNMENT);
        links.add(forgot);
        links.add(resend);
        signIn.add(links);
        signIn.add(Box.createVerticalStrut(8));
        signIn.add(signInMsg);
        signIn.add(Box.createVerticalStrut(10));
        signIn.add(buttonRow(toCreate, cancelIn, signInBtn));

        // ----- Create account panel
        JPanel create = authPanel();
        create.add(dialogHeading("Create account"));
        create.add(Box.createVerticalStrut(10));
        create.add(ssoRow(discordCreate));
        create.add(Box.createVerticalStrut(8));
        create.add(orLabel());
        create.add(Box.createVerticalStrut(8));
        create.add(fieldLabel("Email"));
        create.add(Box.createVerticalStrut(5));
        create.add(createEmail);
        create.add(Box.createVerticalStrut(10));
        create.add(fieldLabel("Password"));
        create.add(Box.createVerticalStrut(5));
        create.add(createPassword);
        create.add(Box.createVerticalStrut(10));
        create.add(fieldLabel("Confirm password"));
        create.add(Box.createVerticalStrut(5));
        create.add(createConfirm);
        create.add(Box.createVerticalStrut(8));
        create.add(strength);
        create.add(Box.createVerticalStrut(4));
        create.add(strengthHint);
        create.add(Box.createVerticalStrut(8));
        create.add(createMsg);
        create.add(Box.createVerticalStrut(10));
        create.add(buttonRow(toSignIn, cancelCreate, createBtn));

        // ----- Reset password panel
        JPanel reset = authPanel();
        reset.add(dialogHeading("Reset password"));
        reset.add(Box.createVerticalStrut(8));
        JLabel resetNote = new JLabel("<html>Enter your email. We will send you a link to<br>choose a new password.</html>");
        resetNote.setFont(uiFont(Font.PLAIN, 12));
        resetNote.setForeground(MUTED);
        resetNote.setAlignmentX(Component.LEFT_ALIGNMENT);
        reset.add(resetNote);
        reset.add(Box.createVerticalStrut(10));
        reset.add(fieldLabel("Email"));
        reset.add(Box.createVerticalStrut(5));
        reset.add(resetEmail);
        reset.add(Box.createVerticalStrut(10));
        reset.add(resetMsg);
        reset.add(Box.createVerticalStrut(10));
        reset.add(buttonRow(resetBack, cancelReset, resetBtn));

        cardPanel.add(signIn, "signin");
        cardPanel.add(create, "create");
        cardPanel.add(reset, "reset");

        Runnable[] showCard = {null};
        showCard[0] = () -> {
            dialog.pack();
            dialog.setLocationRelativeTo(frame);
        };

        final String accountHeader = "NebulaRPG Account \u2014 ";
        toCreate.addActionListener(e -> {
            cards.show(cardPanel, "create");
            parts.header().setText(accountHeader + "Create account");
            createMsg.setText(" ");
            showCard[0].run();
        });
        toSignIn.addActionListener(e -> {
            cards.show(cardPanel, "signin");
            parts.header().setText(accountHeader + "Sign in");
            signInMsg.setText(" ");
            showCard[0].run();
        });
        forgot.addActionListener(e -> {
            resetEmail.setText(signInEmail.getText().trim());
            cards.show(cardPanel, "reset");
            parts.header().setText(accountHeader + "Reset password");
            resetMsg.setText(" ");
            showCard[0].run();
            resetEmail.requestFocusInWindow();
        });
        resetBack.addActionListener(e -> {
            cards.show(cardPanel, "signin");
            parts.header().setText(accountHeader + "Sign in");
            signInMsg.setText(" ");
            showCard[0].run();
        });
        cancelIn.addActionListener(e -> dialog.dispose());
        cancelCreate.addActionListener(e -> dialog.dispose());
        cancelReset.addActionListener(e -> dialog.dispose());

        // Password strength
        DocumentListener strengthListener = new DocumentListener() {
            private void update() {
                strength.set(createPassword.text());
                String t = createPassword.text();
                int score = strength.score();
                String word = score <= 1 ? "Weak" : score <= 2 ? "Medium" : "Strong";
                strengthHint.setText("Use at least " + SupabaseAuth.MIN_PASSWORD_LENGTH
                        + " characters. (" + word + ")");
                strengthHint.setForeground(score <= 1 ? new Color(0xf87171)
                        : score <= 2 ? AMBER : GREEN_FG);
            }

            @Override
            public void insertUpdate(DocumentEvent e) {
                update();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                update();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                update();
            }
        };
        createPassword.field.getDocument().addDocumentListener(strengthListener);

        // Enable/disable helpers
        Consumer<Boolean> enableSignIn = on -> {
            discordIn.setEnabled(on);
            signInEmail.setEnabled(on);
            signInPassword.setEnabled(on);
            forgot.setEnabled(on);
            resend.setEnabled(on);
            toCreate.setEnabled(on);
            cancelIn.setEnabled(on);
            signInBtn.setEnabled(on);
        };
        Consumer<Boolean> enableCreate = on -> {
            discordCreate.setEnabled(on);
            createEmail.setEnabled(on);
            createPassword.setEnabled(on);
            createConfirm.setEnabled(on);
            toSignIn.setEnabled(on);
            cancelCreate.setEnabled(on);
            createBtn.setEnabled(on);
        };
        Consumer<Boolean> enableReset = on -> {
            resetEmail.setEnabled(on);
            resetBack.setEnabled(on);
            cancelReset.setEnabled(on);
            resetBtn.setEnabled(on);
        };

        Runnable startDiscordIn = () -> {
            if (discordFlow.get() != null) return;
            enableSignIn.accept(false);
            signInMsg.setForeground(MUTED);
            signInMsg.setText("Opening Discord in your browser...");
            startDiscord(dialog, signInMsg, discordFlow,
                    () -> enableSignIn.accept(true), () -> enableSignIn.accept(true));
        };
        discordIn.addActionListener(e -> startDiscordIn.run());
        discordCreate.addActionListener(e -> {
            if (discordFlow.get() != null) return;
            enableCreate.accept(false);
            createMsg.setForeground(MUTED);
            createMsg.setText("Opening Discord in your browser...");
            startDiscord(dialog, createMsg, discordFlow,
                    () -> enableCreate.accept(true), () -> enableCreate.accept(true));
        });

        // Sign in submit
        Runnable submitSignIn = () -> {
            String email = signInEmail.getText().trim();
            String password = signInPassword.text();
            if (!isValidEmail(email)) {
                signInMsg.setForeground(AMBER);
                signInMsg.setText("Enter a valid email address.");
                return;
            }
            if (password.isEmpty()) {
                signInMsg.setForeground(AMBER);
                signInMsg.setText("Enter your password.");
                return;
            }
            enableSignIn.accept(false);
            signInMsg.setForeground(MUTED);
            signInMsg.setText("Signing in...");
            Thread t = new Thread(() -> {
                try {
                    SupabaseAuth.Session fresh = auth.signIn(email, password);
                    SwingUtilities.invokeLater(() -> {
                        signedIn(fresh);
                        dialog.dispose();
                    });
                } catch (SupabaseAuth.AuthException ex) {
                    if (ex.getMessage() != null && ex.getMessage().contains("confirm your email")) {
                        resendWanted[0] = true;
                    }
                    SwingUtilities.invokeLater(() -> {
                        enableSignIn.accept(true);
                        resend.setVisible(resendWanted[0]);
                        signInMsg.setForeground(AMBER);
                        signInMsg.setText("<html>" + escapeHtml(ex.getMessage()) + "</html>");
                    });
                } catch (Exception ex) {
                    SwingUtilities.invokeLater(() -> {
                        enableSignIn.accept(true);
                        signInMsg.setForeground(AMBER);
                        signInMsg.setText("Something went wrong. Please try again.");
                    });
                }
            }, "sign-in");
            t.setDaemon(true);
            t.start();
        };
        signInBtn.addActionListener(e -> submitSignIn.run());
        signInEmail.addActionListener(e -> signInPassword.field.requestFocusInWindow());
        signInPassword.field.addActionListener(e -> submitSignIn.run());


        // Create account submit
        Runnable submitCreate = () -> {
            String email = createEmail.getText().trim();
            String password = createPassword.text();
            String confirm = createConfirm.text();
            if (!isValidEmail(email)) {
                createMsg.setForeground(AMBER);
                createMsg.setText("Enter a valid email address.");
                return;
            }
            if (password.length() < SupabaseAuth.MIN_PASSWORD_LENGTH) {
                createMsg.setForeground(AMBER);
                createMsg.setText("Password must be at least " + SupabaseAuth.MIN_PASSWORD_LENGTH + " characters.");
                return;
            }
            if (!password.equals(confirm)) {
                createMsg.setForeground(AMBER);
                createMsg.setText("Passwords do not match.");
                return;
            }
            enableCreate.accept(false);
            createMsg.setForeground(MUTED);
            createMsg.setText("Creating account...");
            Thread t = new Thread(() -> {
                try {
                    SupabaseAuth.SignUpResult result = auth.signUp(email, password);
                    if (result.needsEmailConfirmation) {
                        SwingUtilities.invokeLater(() -> {
                            createPassword.field.setText("");
                            createConfirm.field.setText("");
                            enableCreate.accept(true);
                            resendWanted[0] = true;
                            resend.setVisible(true);
                            cards.show(cardPanel, "signin");
                            parts.header().setText(accountHeader + "Sign in");
                            signInMsg.setForeground(GREEN_FG);
                            signInMsg.setText("<html>Account created. Check your email and click the<br>confirmation link, then sign in here.</html>");
                            showCard[0].run();
                        });
                        return;
                    }
                    SupabaseAuth.Session fresh = result.session;
                    SwingUtilities.invokeLater(() -> {
                        signedIn(fresh);
                        dialog.dispose();
                    });
                } catch (SupabaseAuth.AuthException ex) {
                    if (ex.getMessage() != null && ex.getMessage().contains("confirm your email")) {
                        resendWanted[0] = true;
                    }
                    SwingUtilities.invokeLater(() -> {
                        enableCreate.accept(true);
                        createMsg.setForeground(AMBER);
                        createMsg.setText("<html>" + escapeHtml(ex.getMessage()) + "</html>");
                    });
                } catch (Exception ex) {
                    SwingUtilities.invokeLater(() -> {
                        enableCreate.accept(true);
                        createMsg.setForeground(AMBER);
                        createMsg.setText("Something went wrong. Please try again.");
                    });
                }
            }, "sign-up");
            t.setDaemon(true);
            t.start();
        };
        createBtn.addActionListener(e -> submitCreate.run());
        createEmail.addActionListener(e -> createPassword.field.requestFocusInWindow());
        createPassword.field.addActionListener(e -> createConfirm.field.requestFocusInWindow());
        createConfirm.field.addActionListener(e -> submitCreate.run());

        // Reset password submit
        Runnable submitReset = () -> {
            String email = resetEmail.getText().trim();
            if (!isValidEmail(email)) {
                resetMsg.setForeground(AMBER);
                resetMsg.setText("Enter a valid email address.");
                return;
            }
            enableReset.accept(false);
            resetMsg.setForeground(MUTED);
            resetMsg.setText("Sending reset email...");
            Thread t = new Thread(() -> {
                try {
                    auth.resetPassword(email);
                    SwingUtilities.invokeLater(() -> {
                        enableReset.accept(true);
                        resetMsg.setForeground(GREEN_FG);
                        resetMsg.setText("<html>If an account exists for that email, a reset<br>link is on its way. Check your inbox.</html>");
                    });
                } catch (SupabaseAuth.AuthException ex) {
                    SwingUtilities.invokeLater(() -> {
                        enableReset.accept(true);
                        resetMsg.setForeground(AMBER);
                        resetMsg.setText("<html>" + escapeHtml(ex.getMessage()) + "</html>");
                    });
                } catch (Exception ex) {
                    SwingUtilities.invokeLater(() -> {
                        enableReset.accept(true);
                        resetMsg.setForeground(AMBER);
                        resetMsg.setText("Something went wrong. Please try again.");
                    });
                }
            }, "reset-password");
            t.setDaemon(true);
            t.start();
        };
        resetBtn.addActionListener(e -> submitReset.run());
        resetEmail.addActionListener(e -> submitReset.run());

        // Resend confirmation
        resend.addActionListener(e -> {
            String email = signInEmail.getText().trim();
            if (!isValidEmail(email)) {
                signInMsg.setForeground(AMBER);
                signInMsg.setText("Enter a valid email address.");
                return;
            }
            resend.setEnabled(false);
            signInMsg.setForeground(MUTED);
            signInMsg.setText("Sending confirmation email...");
            Thread t = new Thread(() -> {
                try {
                    auth.resendConfirmation(email);
                    SwingUtilities.invokeLater(() -> {
                        resend.setEnabled(true);
                        signInMsg.setForeground(GREEN_FG);
                        signInMsg.setText("<html>If this account is not confirmed yet, a new<br>confirmation email is on its way. Check your inbox.</html>");
                    });
                } catch (SupabaseAuth.AuthException ex) {
                    SwingUtilities.invokeLater(() -> {
                        resend.setEnabled(true);
                        signInMsg.setForeground(AMBER);
                        signInMsg.setText("<html>" + escapeHtml(ex.getMessage()) + "</html>");
                    });
                } catch (Exception ex) {
                    SwingUtilities.invokeLater(() -> {
                        resend.setEnabled(true);
                        signInMsg.setForeground(AMBER);
                        signInMsg.setText("Something went wrong. Please try again.");
                    });
                }
            }, "resend-confirmation");
            t.setDaemon(true);
            t.start();
        });

        dialog.pack();
        dialog.setLocationRelativeTo(frame);
        dialog.setVisible(true);
    }

    /** Runs the Discord PKCE flow for the auth dialog and signs the player in on success. */
    private void startDiscord(JDialog dialog, JLabel message, AtomicReference<DiscordOAuth.Pending> flowRef,
                              Runnable onSuccessEnable, Runnable onErrorEnable) {
        Thread t = new Thread(() -> {
            DiscordOAuth.Pending flow = null;
            try {
                String verifier = DiscordOAuth.newVerifier();
                String challenge = DiscordOAuth.challenge(verifier);
                flow = DiscordOAuth.start();
                flowRef.set(flow);
                DiscordOAuth.openBrowser(SupabaseAuth.discordAuthorizeUrl(DiscordOAuth.REDIRECT_URI, challenge));
                SwingUtilities.invokeLater(() -> {
                    message.setForeground(MUTED);
                    message.setText("<html>Finish signing in with Discord in your browser.<br>This window updates by itself.</html>");
                });
                String code = DiscordOAuth.waitForCode(flow);
                flow.close();
                if (!dialog.isDisplayable()) {
                    throw new DiscordOAuth.CancelledException();
                }
                SupabaseAuth.Session fresh = auth.signInWithPkce(code, verifier);
                SwingUtilities.invokeLater(() -> {
                    signedIn(fresh);
                    dialog.dispose();
                });
            } catch (DiscordOAuth.CancelledException ex) {
                // The dialog was closed. Nothing to show.
            } catch (SupabaseAuth.AuthException ex) {
                String msg = ex.getMessage() == null ? "Discord sign in failed. Please try again." : ex.getMessage();
                SwingUtilities.invokeLater(() -> {
                    onErrorEnable.run();
                    message.setForeground(AMBER);
                    message.setText("<html>" + escapeHtml(msg) + "</html>");
                });
            } catch (DiscordOAuth.FlowException ex) {
                SwingUtilities.invokeLater(() -> {
                    onErrorEnable.run();
                    message.setForeground(AMBER);
                    message.setText("<html>" + escapeHtml(ex.getMessage()) + "</html>");
                });
            } catch (Exception ex) {
                SwingUtilities.invokeLater(() -> {
                    onErrorEnable.run();
                    message.setForeground(AMBER);
                    message.setText("Something went wrong. Please try again.");
                });
            } finally {
                if (flow != null) flow.close();
                flowRef.compareAndSet(flow, null);
            }
        }, "discord-sign-in");
        t.setDaemon(true);
        t.start();
    }

    private static JPanel authPanel() {
        JPanel p = new JPanel();
        p.setBackground(CARD);
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
        return p;
    }

    private static JPanel buttonRow(Component west, Component... rightButtons) {
        JPanel row = new JPanel(new BorderLayout(8, 0));
        row.setOpaque(false);
        row.setAlignmentX(Component.LEFT_ALIGNMENT);
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 40));
        if (west != null) row.add(west, BorderLayout.WEST);
        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        right.setOpaque(false);
        for (Component c : rightButtons) right.add(c);
        row.add(right, BorderLayout.EAST);
        return row;
    }

    private static JLabel dialogHeading(String text) {
        JLabel l = new JLabel(text);
        l.setFont(displayFont(Font.BOLD, 18));
        l.setForeground(TEXT);
        l.setAlignmentX(Component.LEFT_ALIGNMENT);
        return l;
    }

    private static JLabel authMessage() {
        JLabel l = new JLabel(" ");
        l.setFont(uiFont(Font.PLAIN, 12));
        l.setForeground(AMBER);
        l.setAlignmentX(Component.LEFT_ALIGNMENT);
        return l;
    }

    private static JLabel orLabel() {
        JLabel l = new JLabel("or use your email", SwingConstants.CENTER);
        l.setFont(uiFont(Font.PLAIN, 11));
        l.setForeground(MUTED);
        l.setAlignmentX(Component.LEFT_ALIGNMENT);
        l.setMaximumSize(new Dimension(Integer.MAX_VALUE, 18));
        return l;
    }

    /** Row of small sign-in provider buttons: Discord works; Google and GitHub are not ready yet. */
    private static JPanel ssoRow(JButton discord) {
        JPanel row = new JPanel(new FlowLayout(FlowLayout.CENTER, 10, 0));
        row.setOpaque(false);
        row.setAlignmentX(Component.LEFT_ALIGNMENT);
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 40));
        row.add(discord);
        row.add(new SsoButton(SsoButton.GOOGLE));
        row.add(new SsoButton(SsoButton.GITHUB));
        return row;
    }

    /** Small square sign-in icon button. */
    static final class SsoButton extends JButton {
        static final int DISCORD = 0;
        static final int GOOGLE = 1;
        static final int GITHUB = 2;
        private final int kind;
        private boolean over;

        SsoButton(int kind) {
            this.kind = kind;
            setContentAreaFilled(false);
            setFocusPainted(false);
            setBorderPainted(false);
            setOpaque(false);
            Dimension d = new Dimension(46, 38);
            setPreferredSize(d);
            setMinimumSize(d);
            setMaximumSize(d);
            if (kind == DISCORD) {
                setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
                setToolTipText("Sign in with Discord");
            } else {
                setCursor(Cursor.getPredefinedCursor(Cursor.DEFAULT_CURSOR));
                setToolTipText("Not available yet");
            }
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
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            int w = getWidth();
            int h = getHeight();
            boolean available = kind == DISCORD;
            Color fill;
            if (available) {
                fill = isEnabled() ? (over ? new Color(0x4752c4) : new Color(0x5865f2)) : new Color(0x2a3140);
            } else {
                fill = over ? new Color(0x1d232e) : new Color(0x161b24);
            }
            g2.setColor(fill);
            g2.fillRoundRect(0, 0, w, h, 10, 10);
            g2.setColor(available ? new Color(255, 255, 255, 30) : new Color(0x2a303c));
            g2.drawRoundRect(0, 0, w - 1, h - 1, 10, 10);
            int cx = w / 2;
            int cy = h / 2;
            Color iconColor = available ? Color.WHITE
                    : new Color(over ? 0x9aa1ad : 0x5c6472);
            paintSsoIcon(g2, kind, cx, cy, iconColor, fill);
            g2.dispose();
        }
    }

    private static void paintSsoIcon(Graphics2D g2, int kind, int cx, int cy, Color color, Color cut) {
        switch (kind) {
            case SsoButton.DISCORD -> {
                // Simple game controller face.
                g2.setColor(color);
                g2.fillRoundRect(cx - 11, cy - 6, 22, 14, 9, 9);
                g2.setColor(cut);
                g2.fillOval(cx - 7, cy - 1, 4, 4);
                g2.fillOval(cx + 3, cy - 1, 4, 4);
                g2.fillRect(cx - 5, cy + 4, 10, 3);
            }
            case SsoButton.GOOGLE -> {
                g2.setColor(color);
                g2.setFont(displayFont(Font.BOLD, 19));
                FontMetrics fm = g2.getFontMetrics();
                g2.drawString("G", cx - fm.stringWidth("G") / 2, cy + fm.getAscent() / 2 - 2);
            }
            default -> {
                // Simple cat mark for GitHub.
                g2.setColor(color);
                Polygon ears = new Polygon(
                        new int[]{cx - 9, cx - 9, cx - 3},
                        new int[]{cy + 1, cy - 10, cy - 3}, 3);
                g2.fillPolygon(ears);
                Polygon ears2 = new Polygon(
                        new int[]{cx + 9, cx + 9, cx + 3},
                        new int[]{cy + 1, cy - 10, cy - 3}, 3);
                g2.fillPolygon(ears2);
                g2.fillOval(cx - 9, cy - 6, 18, 15);
                g2.setColor(cut);
                g2.fillOval(cx - 6, cy - 1, 3, 3);
                g2.fillOval(cx + 3, cy - 1, 3, 3);
                g2.fillRect(cx - 2, cy + 4, 4, 2);
            }
        }
    }

    private static RoundedButton linkButton(String text) {
        RoundedButton b = new RoundedButton(text, CARD, new Color(0x7aa2ff), CARD);
        b.setFont(uiFont(Font.PLAIN, 11));
        b.setBorder(new EmptyBorder(4, 0, 4, 12));
        b.setContentAreaFilled(false);
        return b;
    }

    private static JLabel fieldLabel(String text) {
        JLabel l = new JLabel(text);
        l.setFont(uiFont(Font.BOLD, 12));
        l.setForeground(new Color(0xc4c9d2));
        l.setAlignmentX(Component.LEFT_ALIGNMENT);
        return l;
    }

    private static JTextField textField() {
        JTextField f = new JTextField();
        f.setMaximumSize(new Dimension(Integer.MAX_VALUE, 36));
        f.setPreferredSize(new Dimension(380, 36));
        f.setFont(uiFont(Font.PLAIN, 13));
        f.setBackground(FIELD);
        f.setForeground(TEXT);
        f.setCaretColor(TEXT);
        f.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(BORDER), new EmptyBorder(4, 10, 4, 10)));
        f.setAlignmentX(Component.LEFT_ALIGNMENT);
        return f;
    }

    private static JTextField readOnlyField(String text) {
        JTextField f = textField();
        f.setText(text);
        f.setEditable(false);
        f.setFocusable(false);
        f.setForeground(new Color(0xd7dbe2));
        return f;
    }

    /** Password field with a small show/hide eye button. */
    static final class PasswordInput extends JPanel {
        final JPasswordField field = new JPasswordField();
        private boolean shown;

        PasswordInput() {
            super(new BorderLayout());
            setBackground(FIELD);
            setAlignmentX(Component.LEFT_ALIGNMENT);
            setMaximumSize(new Dimension(Integer.MAX_VALUE, 36));
            setPreferredSize(new Dimension(380, 36));
            setBorder(BorderFactory.createLineBorder(BORDER));
            field.setFont(uiFont(Font.PLAIN, 13));
            field.setBackground(FIELD);
            field.setForeground(TEXT);
            field.setCaretColor(TEXT);
            field.setBorder(new EmptyBorder(4, 10, 4, 4));
            field.setEchoChar('\u2022');
            IconButton eye = new IconButton(IconKind.EYE);
            eye.setPreferredSize(new Dimension(34, 30));
            eye.setToolTipText("Show or hide password");
            eye.addActionListener(e -> {
                shown = !shown;
                field.setEchoChar(shown ? (char) 0 : '\u2022');
                field.requestFocusInWindow();
            });
            add(field, BorderLayout.CENTER);
            add(eye, BorderLayout.EAST);
        }

        String text() {
            return new String(field.getPassword());
        }
    }

    /** Five-segment password strength bar. */
    static final class StrengthBar extends JComponent {
        private int score;
        private static final Color[] COLORS = {
                new Color(0xf87171), new Color(0xf59e0b), new Color(0xfacc15),
                new Color(0x4ade80), new Color(0x34d399)};

        StrengthBar() {
            setAlignmentX(Component.LEFT_ALIGNMENT);
            setMaximumSize(new Dimension(Integer.MAX_VALUE, 6));
            setPreferredSize(new Dimension(380, 6));
        }

        void set(String password) {
            int s = 0;
            if (password != null) {
                if (password.length() >= 8) s++;
                if (password.length() >= SupabaseAuth.MIN_PASSWORD_LENGTH) s++;
                if (password.matches(".*[A-Z].*") && password.matches(".*[a-z].*")) s++;
                if (password.matches(".*\\d.*")) s++;
                if (password.matches(".*[^A-Za-z0-9].*")) s++;
                if (password.length() < SupabaseAuth.MIN_PASSWORD_LENGTH) s = Math.min(s, 2);
                if (password.length() >= SupabaseAuth.MIN_PASSWORD_LENGTH && s < 3) s = 3;
            }
            score = Math.max(0, Math.min(5, s));
            repaint();
        }

        int score() {
            return score;
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int n = 5;
            int gap = 4;
            int w = getWidth();
            int seg = (w - gap * (n - 1)) / n;
            for (int i = 0; i < n; i++) {
                int x = i * (seg + gap);
                g2.setColor(i < score ? COLORS[Math.max(0, Math.min(COLORS.length - 1, score - 1))]
                        : new Color(0x2a303c));
                g2.fillRoundRect(x, 0, seg, getHeight(), 4, 4);
            }
            g2.dispose();
        }
    }

    private static boolean isValidEmail(String email) {
        return email != null && email.length() <= 254
                && email.matches("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");
    }

    private static String escapeHtml(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    // ------------------------------------------------------------ Settings

    private void settingsDialog() {
        DialogParts parts = createDialog("Settings \u2014 Launcher settings");
        JDialog dialog = parts.dialog;
        JPanel content = parts.body;

        content.add(dialogHeading("Launcher Settings"));
        content.add(Box.createVerticalStrut(14));

        content.add(fieldLabel("Data folder"));
        content.add(Box.createVerticalStrut(5));
        content.add(folderRow(BASE.toString(), false));
        content.add(Box.createVerticalStrut(12));
        content.add(fieldLabel("Game folder"));
        content.add(Box.createVerticalStrut(5));
        content.add(folderRow(VERSIONS.toString(), true));
        content.add(Box.createVerticalStrut(12));
        content.add(fieldLabel("Release source"));
        content.add(Box.createVerticalStrut(5));
        content.add(readOnlyField("GitHub (public release, no token needed)"));
        content.add(Box.createVerticalStrut(14));

        long used = folderSize(BASE);
        long free = BASE.toFile().getUsableSpace();
        if (free <= 0) {
            try {
                Files.createDirectories(BASE);
                free = BASE.toFile().getUsableSpace();
            } catch (IOException ignored) {
            }
        }
        JLabel disk = new JLabel("Disk usage: " + formatBytes(used) + " / " + formatBytes(free) + " available");
        disk.setFont(uiFont(Font.PLAIN, 11));
        disk.setForeground(MUTED);
        disk.setAlignmentX(Component.LEFT_ALIGNMENT);
        content.add(disk);
        content.add(Box.createVerticalStrut(6));
        double frac = (used + free) > 0 ? Math.min(1.0, (double) used / (used + free)) : 0;
        ProgressBar bar = new ProgressBar();
        bar.setFraction(Math.max(0.02, frac));
        bar.setAlignmentX(Component.LEFT_ALIGNMENT);
        bar.setMaximumSize(new Dimension(Integer.MAX_VALUE, 8));
        bar.setPreferredSize(new Dimension(380, 8));
        content.add(bar);
        content.add(Box.createVerticalStrut(18));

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
        content.add(buttonRow(null, open, close));

        dialog.pack();
        dialog.setLocationRelativeTo(frame);
        dialog.setVisible(true);
    }

    private static JPanel folderRow(String path, boolean game) {
        JPanel row = new JPanel(new BorderLayout(6, 0));
        row.setOpaque(false);
        row.setAlignmentX(Component.LEFT_ALIGNMENT);
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 36));
        row.add(readOnlyField(path), BorderLayout.CENTER);
        IconButton browse = new IconButton(IconKind.FOLDER);
        browse.setPreferredSize(new Dimension(36, 34));
        browse.setToolTipText(game ? "Open game folder" : "Open data folder");
        browse.addActionListener(e -> {
            try {
                Files.createDirectories(Path.of(path));
                Desktop.getDesktop().open(Path.of(path).toFile());
            } catch (Exception ignored) {
            }
        });
        row.add(browse, BorderLayout.EAST);
        return row;
    }

    private static JLabel infoLabel(String text) {
        JLabel l = new JLabel(text);
        l.setFont(uiFont(Font.PLAIN, 12));
        l.setForeground(MUTED);
        l.setAlignmentX(Component.LEFT_ALIGNMENT);
        l.setBorder(new EmptyBorder(2, 0, 2, 0));
        return l;
    }

    private static long folderSize(Path dir) {
        if (!Files.isDirectory(dir)) return 0;
        try (Stream<Path> walk = Files.walk(dir)) {
            return walk.filter(Files::isRegularFile).mapToLong(p -> {
                try {
                    return Files.size(p);
                } catch (IOException e) {
                    return 0L;
                }
            }).sum();
        } catch (IOException e) {
            return 0;
        }
    }

    private static String formatBytes(long bytes) {
        if (bytes < 1024) return bytes + " B";
        double kb = bytes / 1024.0;
        if (kb < 1024) return String.format(Locale.US, "%.0f KB", kb);
        double mb = kb / 1024.0;
        if (mb < 1024) return String.format(Locale.US, "%.1f MB", mb);
        return String.format(Locale.US, "%.2f GB", mb / 1024.0);
    }

    // -------------------------------------------------------------- GitHub

    private record Release(String tag, String downloadUrl, long size) {
    }

    /**
     * Finds the newest published release, pre-releases (alpha builds) included.
     * GitHub lists releases newest first, so the first one with the game jar is the one to use.
     */
    private Release fetchLatestRelease() throws IOException, InterruptedException {
        URI uri = URI.create("https://api.github.com/repos/" + repo() + "/releases?per_page=20");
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
        IOException problem = null;
        while (tagMatcher.find()) {
            String tag = tagMatcher.group(1);
            Matcher assetsMatcher = Pattern.compile("\"assets\"\\s*:\\s*\\[(.*?)\\]", Pattern.DOTALL)
                    .matcher(body);
            assetsMatcher.region(tagMatcher.end(), body.length());
            String expected = "NebulaRPG-" + stripV(tag) + ".jar";
            if (!assetsMatcher.find()) {
                problem = new IOException("No assets in release " + tag);
                continue;
            }
            String assets = assetsMatcher.group(1);
            Matcher assetMatcher = Pattern.compile(
                            "\"id\"\\s*:\\s*(\\d+)[^{}]*?\"name\"\\s*:\\s*\"([^\"]+)\"[^{}]*?\"size\"\\s*:\\s*(\\d+)")
                    .matcher(assets);
            while (assetMatcher.find()) {
                if (expected.equals(assetMatcher.group(2))) {
                    String url = "https://api.github.com/repos/" + repo() + "/releases/assets/" + assetMatcher.group(1);
                    long size = -1;
                    try {
                        size = Long.parseLong(assetMatcher.group(3));
                    } catch (NumberFormatException ignored) {
                    }
                    return new Release(tag, url, size);
                }
            }
            // Some API answers put size before name; fall back to the simple pattern.
            Matcher fallback = Pattern.compile("\"id\"\\s*:\\s*(\\d+)[^{}]*?\"name\"\\s*:\\s*\"([^\"]+)\"")
                    .matcher(assets);
            while (fallback.find()) {
                if (expected.equals(fallback.group(2))) {
                    String url = "https://api.github.com/repos/" + repo() + "/releases/assets/" + fallback.group(1);
                    return new Release(tag, url, -1);
                }
            }
            problem = new IOException("Release " + tag + " has no " + expected);
        }
        throw problem != null ? problem : new IOException("No releases found");
    }

    private static String describe(String body) {
        if (body == null || body.isBlank()) return "";
        String flat = body.replaceAll("\\s+", " ");
        return ": " + flat.substring(0, Math.min(160, flat.length()));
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

    /** Tag of the newest game version on disk, or null when no game is installed. */
    private String installedTag() {
        if (!Files.isDirectory(VERSIONS)) return null;
        String newest = null;
        long newestTime = -1;
        try (Stream<Path> dirs = Files.list(VERSIONS)) {
            for (Path dir : dirs.filter(Files::isDirectory).toList()) {
                String tag = dir.getFileName().toString();
                Path jar = jarFor(tag);
                if (jar == null) continue;
                long time = Files.getLastModifiedTime(jar).toMillis();
                if (time > newestTime) {
                    newestTime = time;
                    newest = tag;
                }
            }
        } catch (IOException ignored) {
        }
        return newest;
    }

    /** At startup: drops every older game version except the newest one. */
    private void pruneOldVersions() {
        String keep = installedTag();
        if (keep != null) removeOtherVersions(keep);
    }

    /** Deletes everything in the versions folder except keepTag, so old updates are not kept. */
    private void removeOtherVersions(String keepTag) {
        if (!Files.isDirectory(VERSIONS)) return;
        try (Stream<Path> entries = Files.list(VERSIONS)) {
            for (Path entry : entries.toList()) {
                if (entry.getFileName().toString().equals(keepTag)) continue;
                deleteRecursively(entry);
            }
        } catch (IOException ignored) {
        }
    }

    private static void deleteRecursively(Path path) {
        try (Stream<Path> walk = Files.walk(path)) {
            for (Path p : walk.sorted(Comparator.reverseOrder()).toList()) {
                try {
                    Files.deleteIfExists(p);
                } catch (IOException ignored) {
                }
            }
        } catch (IOException ignored) {
        }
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

    private String repo() {
        return loadConfig().getProperty("repo", DEFAULT_REPO);
    }

    private static final String BODY_FAMILY = pickFont(
            "Segoe UI Variable Text", "Segoe UI Variable Small", "Segoe UI", "SansSerif");
    private static final String DISPLAY_FAMILY = pickFont(
            "Segoe UI Variable Display", "Segoe UI Variable Text", "Segoe UI", "SansSerif");

    private static String pickFont(String... candidates) {
        java.util.Set<String> available = new java.util.HashSet<>(java.util.Arrays.asList(
                GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames()));
        for (String name : candidates) {
            if (available.contains(name)) return name;
        }
        return "SansSerif";
    }

    private static Font uiFont(int style, float size) {
        return new Font(BODY_FAMILY, style, 12).deriveFont(size);
    }

    private static Font displayFont(int style, float size) {
        return new Font(DISPLAY_FAMILY, style, 12).deriveFont(size);
    }

    /** Loads the NebulaRPG logo from resources and scales it smoothly. Falls back to the drawn icon. */
    private static BufferedImage loadLogo(int size) {
        try (InputStream in = LauncherMain.class.getResourceAsStream("/icons/nebulapg.png")) {
            if (in != null) {
                BufferedImage src = ImageIO.read(in);
                if (src != null) {
                    BufferedImage out = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
                    Graphics2D g = out.createGraphics();
                    g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
                    g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
                    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                    g.drawImage(src, 0, 0, size, size, null);
                    g.dispose();
                    return out;
                }
            }
        } catch (Exception ignored) {
        }
        return drawLogo(size);
    }

    private static BufferedImage drawLogo(int size) {
        BufferedImage img = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        int s = size / 4;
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

    enum IconKind {
        HOME, CART, GEAR, PERSON, FOLDER, EYE
    }

    /** Small console logger used for background errors that are not shown as a dialog. */
    static final class ServerLog {
        static void quiet(String tag, String message) {
            if (message == null || message.isBlank()) return;
            System.err.println("[launcher:" + tag + "] " + message);
        }
    }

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
            g2.fill(new RoundRectangle2D.Float(0, 0, getWidth(), getHeight(), 9, 9));
            g2.dispose();
            super.paintComponent(g);
        }
    }

    /** Icon-only button with drawn vector icons. */
    static final class IconButton extends JButton {
        private final IconKind kind;
        private boolean over;

        IconButton(IconKind kind) {
            this.kind = kind;
            setContentAreaFilled(false);
            setFocusPainted(false);
            setBorderPainted(false);
            setOpaque(false);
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
                g2.fillRoundRect(0, 0, getWidth(), getHeight(), 8, 8);
            }
            paintIcon(g2, kind, getWidth() / 2, getHeight() / 2, 14, new Color(0xc4c9d2));
            g2.dispose();
        }
    }

    static final void paintIcon(Graphics2D g2, IconKind kind, int cx, int cy, int size, Color color) {
        g2.setColor(color);
        g2.setStroke(new BasicStroke(1.7f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        int s = size;
        switch (kind) {
            case HOME -> {
                int[] xs = {cx - s + 2, cx, cx + s - 2};
                int[] ys = {cy - 1, cy - s + 1, cy - 1};
                g2.drawPolyline(xs, ys, 3);
                g2.drawLine(cx - s + 4, cy - 1, cx - s + 4, cy + s - 3);
                g2.drawLine(cx + s - 4, cy - 1, cx + s - 4, cy + s - 3);
                g2.drawLine(cx - s + 4, cy + s - 3, cx + s - 4, cy + s - 3);
                g2.drawLine(cx - 2, cy + s - 3, cx - 2, cy + 2);
                g2.drawLine(cx + 2, cy + s - 3, cx + 2, cy + 2);
            }
            case CART -> {
                g2.drawLine(cx - s + 1, cy - s + 4, cx - s + 4, cy - s + 4);
                g2.drawLine(cx - s + 4, cy - s + 4, cx - s + 6, cy + 3);
                g2.drawLine(cx - s + 6, cy + 3, cx + s - 3, cy + 3);
                g2.drawLine(cx + s - 3, cy + 3, cx + s - 1, cy - s + 7);
                g2.drawLine(cx + s - 1, cy - s + 7, cx - s + 4, cy - s + 7);
                g2.fillOval(cx - s + 5, cy + s - 5, 3, 3);
                g2.fillOval(cx + s - 8, cy + s - 5, 3, 3);
            }
            case GEAR -> {
                paintGear(g2, cx, cy, s, color);
            }
            case PERSON -> {
                g2.drawOval(cx - 4, cy - s + 2, 8, 8);
                g2.drawArc(cx - s + 2, cy + 1, (s - 2) * 2, s + 4, 0, 180);
            }
            case FOLDER -> {
                int[] xs = {cx - s + 2, cx - 5, cx - 3, cx + s - 2, cx + s - 2, cx - s + 2};
                int[] ys = {cy - 5, cy - 7, cy - 4, cy - 4, cy + 5, cy + 5};
                g2.drawPolygon(xs, ys, 6);
            }
            case EYE -> {
                g2.drawArc(cx - s + 2, cy - 5, (s - 2) * 2, 10, 0, 180);
                g2.drawArc(cx - s + 2, cy - 5, (s - 2) * 2, 10, 180, 180);
                g2.fillOval(cx - 2, cy - 2, 4, 4);
            }
        }
    }

    private static void paintGear(Graphics2D g2, int cx, int cy, int s, Color color) {
        g2.setColor(color);
        for (int i = 0; i < 8; i++) {
            java.awt.geom.AffineTransform old = g2.getTransform();
            g2.rotate(i * Math.PI / 4, cx, cy);
            g2.fillRect(cx - 1, cy - s, 2, 4);
            g2.setTransform(old);
        }
        g2.setStroke(new BasicStroke(1.7f));
        g2.drawOval(cx - s + 4, cy - s + 4, (s - 4) * 2, (s - 4) * 2);
    }

    /** Sidebar button with an icon and an optional small label. */
    static final class SideButton extends JButton {
        private final IconKind kind;
        private final String label;
        private boolean active;
        private boolean over;

        SideButton(IconKind kind, String label) {
            this.kind = kind;
            this.label = label;
            setContentAreaFilled(false);
            setFocusPainted(false);
            setBorderPainted(false);
            setOpaque(false);
            setAlignmentX(Component.CENTER_ALIGNMENT);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            int h = label == null ? 40 : 56;
            setPreferredSize(new Dimension(48, h));
            setMaximumSize(new Dimension(48, h));
            setMinimumSize(new Dimension(48, h));
            setToolTipText(label != null ? label : (kind == IconKind.GEAR ? "Settings" : "Account"));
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

        void setActive(boolean value) {
            active = value;
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            if (active) {
                g2.setColor(new Color(0x1c3a32));
                g2.fillRoundRect(2, 1, getWidth() - 4, getHeight() - 2, 10, 10);
            } else if (over) {
                g2.setColor(BTN);
                g2.fillRoundRect(2, 1, getWidth() - 4, getHeight() - 2, 10, 10);
            }
            Color fg = active ? GREEN_FG : new Color(0xc4c9d2);
            int cx = getWidth() / 2;
            int iconY = label == null ? getHeight() / 2 : 20;
            paintIcon(g2, kind, cx, iconY, 10, fg);
            if (label != null) {
                g2.setColor(fg);
                g2.setFont(uiFont(Font.BOLD, 9));
                FontMetrics fm = g2.getFontMetrics();
                g2.drawString(label, cx - fm.stringWidth(label) / 2, 46);
            }
            g2.dispose();
        }
    }

    static final class WindowButton extends JButton {
        static final int MIN = 0;
        static final int MAX = 1;
        static final int CLOSE = 2;
        private final int kind;
        private boolean over;

        WindowButton(int kind) {
            this.kind = kind;
            setContentAreaFilled(false);
            setFocusPainted(false);
            setBorderPainted(false);
            setOpaque(false);
            setPreferredSize(new Dimension(40, 30));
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
                g2.setColor(kind == CLOSE ? new Color(0xc0392b) : new Color(0x2a2f39));
                g2.fillRoundRect(0, 0, getWidth(), getHeight(), 8, 8);
            }
            g2.setColor(kind == CLOSE && over ? Color.WHITE : new Color(0xc4c9d2));
            g2.setStroke(new BasicStroke(1.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            int cx = getWidth() / 2;
            int cy = getHeight() / 2;
            switch (kind) {
                case CLOSE -> {
                    g2.drawLine(cx - 5, cy - 5, cx + 5, cy + 5);
                    g2.drawLine(cx + 5, cy - 5, cx - 5, cy + 5);
                }
                case MAX -> g2.drawRect(cx - 5, cy - 5, 10, 10);
                default -> g2.drawLine(cx - 6, cy, cx + 6, cy);
            }
            g2.dispose();
        }
    }

    /** Top bar pill showing the player's credits with our own nebula crystal icon. */
    static final class CreditsPill extends JComponent {
        private long credits;
        private boolean signedIn;

        CreditsPill() {
            setOpaque(false);
            setFont(uiFont(Font.BOLD, 12));
            setPreferredSize(new Dimension(140, 30));
            setToolTipText("Nebula Credits");
        }

        void setCredits(long credits, boolean signedIn) {
            this.credits = credits;
            this.signedIn = signedIn;
            revalidate();
            repaint();
        }

        private String text() {
            return NumberFormat.getIntegerInstance(Locale.US).format(credits) + " Credits";
        }

        @Override
        public Dimension getPreferredSize() {
            FontMetrics fm = getFontMetrics(getFont());
            return new Dimension(fm.stringWidth(text()) + 42, 30);
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g2.setColor(new Color(0x222835));
            g2.fillRoundRect(0, 0, getWidth(), getHeight(), 9, 9);
            g2.setColor(BORDER);
            g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 9, 9);
            paintCreditIcon(g2, 16, getHeight() / 2, 9);
            g2.setColor(signedIn ? TEXT : new Color(0xc4c9d2));
            g2.setFont(getFont());
            FontMetrics fm = g2.getFontMetrics();
            g2.drawString(text(), 30, (getHeight() - fm.getHeight()) / 2 + fm.getAscent());
            g2.dispose();
        }
    }

    /** Original Nebula Credits icon: a glowing crystal coin drawn in code. */
    static void paintCreditIcon(Graphics2D g2, int cx, int cy, int r) {
        Graphics2D c = (Graphics2D) g2.create();
        c.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        // Outer coin
        java.awt.geom.Ellipse2D coin = new java.awt.geom.Ellipse2D.Float(cx - r, cy - r, r * 2f, r * 2f);
        c.setPaint(new GradientPaint(cx - r, cy - r, new Color(0x7c5cff), cx + r, cy + r, new Color(0x22d3a6)));
        c.fill(coin);
        c.setColor(new Color(0x0b1020, true));
        c.setStroke(new BasicStroke(Math.max(1f, r / 5f)));
        c.draw(new java.awt.geom.Ellipse2D.Float(cx - r + 1.5f, cy - r + 1.5f, r * 2f - 3f, r * 2f - 3f));
        // Inner faceted gem
        Polygon gem = new Polygon(
                new int[]{cx, cx + Math.round(r * 0.55f), cx, cx - Math.round(r * 0.55f)},
                new int[]{cy - Math.round(r * 0.62f), cy, cy + Math.round(r * 0.62f), cy}, 4);
        c.setColor(new Color(0xe9f7ff));
        c.fill(gem);
        c.setColor(new Color(0x8fe8ff));
        Polygon low = new Polygon(
                new int[]{cx, cx + Math.round(r * 0.55f), cx},
                new int[]{cy, cy, cy + Math.round(r * 0.62f)}, 3);
        c.fill(low);
        c.dispose();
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

        @Override
        public Dimension getPreferredSize() {
            FontMetrics fm = getFontMetrics(getFont());
            return new Dimension(fm.stringWidth(text) + 18, fm.getHeight() + 6);
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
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

    /** Rounded list row that highlights on hover. */
    static final class HoverRow extends JPanel {
        private boolean over;

        HoverRow(LayoutManager lm) {
            super(lm);
            setOpaque(false);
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
            if (over) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(new Color(0x222836));
                g2.fillRoundRect(0, 0, getWidth(), getHeight(), 8, 8);
                g2.dispose();
            }
            super.paintComponent(g);
        }
    }

    /** Footer strip with a thin top border line. */
    static final class FooterPanel extends JPanel {
        FooterPanel(LayoutManager lm) {
            super(lm);
            setOpaque(false);
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setColor(BORDER);
            g2.drawLine(0, 0, getWidth(), 0);
            g2.dispose();
        }
    }

    /** Green striped progress bar. */
    static final class ProgressBar extends JComponent {
        private double fraction;
        private String text = "";

        ProgressBar() {
            setOpaque(false);
            setFont(uiFont(Font.BOLD, 10));
        }

        void setFraction(double value) {
            fraction = Math.max(0, Math.min(1, value));
            repaint();
        }

        void setText(String t) {
            text = t == null ? "" : t;
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            int w = getWidth();
            int h = getHeight();
            g2.setColor(new Color(0x232a38));
            g2.fillRoundRect(0, 0, w, h, h, h);
            if (fraction > 0) {
                Shape old = g2.getClip();
                java.awt.geom.RoundRectangle2D fill = new java.awt.geom.RoundRectangle2D.Float(
                        0, 0, Math.max(h, (int) Math.round(w * fraction)), h, h, h);
                g2.setClip(fill);
                g2.setPaint(new GradientPaint(0, 0, new Color(0x36d399), w, 0, new Color(0x22a06b)));
                g2.fillRect(0, 0, w, h);
                g2.setColor(new Color(255, 255, 255, 28));
                int step = 12;
                int offset = (int) ((System.currentTimeMillis() / 60) % step);
                for (int x = -h + offset; x < w + h; x += step) {
                    Polygon stripe = new Polygon(
                            new int[]{x, x + 6, x + 6 + h, x + h},
                            new int[]{h, 0, 0, h}, 4);
                    g2.fillPolygon(stripe);
                }
                g2.setClip(old);
            }
            if (!text.isEmpty()) {
                g2.setColor(Color.WHITE);
                g2.setFont(getFont());
                FontMetrics fm = g2.getFontMetrics();
                g2.drawString(text, w - fm.stringWidth(text) - 8, (h - fm.getHeight()) / 2 + fm.getAscent());
            }
            g2.dispose();
        }
    }

    /** Little pixel landscape thumbnail for a news row. */
    static final class NewsThumb extends JComponent {
        private final int seed;

        NewsThumb(int seed) {
            this.seed = seed;
            setPreferredSize(new Dimension(30, 30));
            setMinimumSize(new Dimension(30, 30));
            setMaximumSize(new Dimension(30, 30));
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            Shape clip = new java.awt.geom.RoundRectangle2D.Float(0, 0, getWidth(), getHeight(), 6, 6);
            g2.setClip(clip);
            int w = getWidth();
            int h = getHeight();
            Color[][] skies = {
                    {new Color(0x2d3f66), new Color(0xf0a56b)},
                    {new Color(0x1f3d4a), new Color(0x4fd1c5)},
                    {new Color(0x3b2f55), new Color(0xc084fc)},
                    {new Color(0x2c4a3a), new Color(0x86efac)},
                    {new Color(0x4a2f3a), new Color(0xf9a8d4)},
            };
            Color[] sky = skies[Math.abs(seed) % skies.length];
            g2.setPaint(new GradientPaint(0, 0, sky[0], 0, h, sky[1]));
            g2.fillRect(0, 0, w, h);
            g2.setColor(new Color(0x1b2a33));
            int block = 5;
            for (int x = 0; x < w; x += block) {
                int top = h - 6 - ((x / block + seed * 2) % 3) * 3;
                g2.fillRect(x, top, block, h - top);
            }
            g2.setColor(new Color(0x2f5c46));
            g2.fillRect(8 + (seed % 3) * 3, h - 16, 4, 10);
            g2.dispose();
        }
    }

    static final class NewsGlyph extends JComponent {
        NewsGlyph() {
            setPreferredSize(new Dimension(14, 14));
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(new Color(0xc4c9d2));
            g2.setStroke(new BasicStroke(1.5f));
            g2.drawRoundRect(1, 1, getWidth() - 3, getHeight() - 3, 3, 3);
            g2.drawLine(4, 5, getWidth() - 4, 5);
            g2.drawLine(4, 8, getWidth() - 4, 8);
            g2.dispose();
        }
    }

    /** Empty webstore illustration: a dim cart inside a rounded tile. */
    static final class EmptyStoreIcon extends JComponent {
        EmptyStoreIcon() {
            setPreferredSize(new Dimension(56, 56));
            setMinimumSize(new Dimension(56, 56));
            setMaximumSize(new Dimension(56, 56));
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(new Color(0x222836));
            g2.fillRoundRect(0, 0, getWidth(), getHeight(), 14, 14);
            paintIcon(g2, IconKind.CART, getWidth() / 2, getHeight() / 2, 12, new Color(0x8a919e));
            g2.dispose();
        }
    }

    /** Original procedural key art drawn in code. No external assets. */
    static final class Banner extends JComponent {
        Banner() {
            setPreferredSize(new Dimension(0, 172));
            setOpaque(true);
        }

        @Override
        protected void paintComponent(Graphics g) {
            int w = getWidth();
            int h = getHeight();
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);

            // Sunset sky
            LinearGradientPaint sky = new LinearGradientPaint(0, 0, 0, h,
                    new float[]{0f, 0.45f, 0.75f, 1f},
                    new Color[]{new Color(0x101d33), new Color(0x3a4e6e), new Color(0xd98a54), new Color(0xf3c078)});
            g2.setPaint(sky);
            g2.fillRect(0, 0, w, h);

            // Stars
            g2.setColor(new Color(255, 255, 255, 150));
            for (int i = 0; i < 34; i++) {
                int x = (int) ((i * 173 + 37) % w);
                int y = (int) ((i * 71 + 11) % (h * 0.5));
                g2.fillRect(x, y, 2, 2);
            }

            // Blocky moon
            g2.setColor(new Color(0xffe2a8));
            g2.fillRect((int) (w * 0.78), (int) (h * 0.14), 30, 30);
            g2.setColor(new Color(0xfff3d0));
            g2.fillRect((int) (w * 0.78) + 7, (int) (h * 0.14) + 7, 16, 16);

            // Clouds
            g2.setColor(new Color(0xe8dff5, true));
            g2.fillRect((int) (w * 0.42), (int) (h * 0.18), 46, 12);
            g2.fillRect((int) (w * 0.42) + 10, (int) (h * 0.18) - 8, 24, 8);
            g2.fillRect((int) (w * 0.62), (int) (h * 0.28), 38, 10);

            // Distant blocky hills
            drawHills(g2, w, h, 0.72f, 16, new Color(0x4a4f6a), 0.021, 0.057, 30, 54, 1.3);
            drawHills(g2, w, h, 0.80f, 14, new Color(0x33575a), 0.017, 0.049, 36, 62, 2.1);

            // Mid blocky trees
            drawTree(g2, (int) (w * 0.08), (int) (h * 0.84), 10, new Color(0x27503f), new Color(0x1b332c));
            drawTree(g2, (int) (w * 0.22), (int) (h * 0.86), 8, new Color(0x2d5c46), new Color(0x1b332c));
            drawTree(g2, (int) (w * 0.86), (int) (h * 0.86), 9, new Color(0x27503f), new Color(0x1b332c));
            drawTree(g2, (int) (w * 0.70), (int) (h * 0.88), 7, new Color(0x2d5c46), new Color(0x1b332c));

            // Near blocky ground
            drawHills(g2, w, h, 0.90f, 12, new Color(0x1e3b34), 0.013, 0.041, 34, 52, 0.4);

            // Darken bottom-left for text
            LinearGradientPaint shade = new LinearGradientPaint(0, 0, w * 0.65f, 0, new float[]{0f, 1f},
                    new Color[]{new Color(0, 0, 0, 165), new Color(0, 0, 0, 0)});
            g2.setPaint(shade);
            g2.fillRect(0, h - 96, w, 96);

            // Logo box
            g2.setColor(new Color(0x14, 0x1a, 0x26, 215));
            g2.fillRoundRect(18, h - 82, 62, 62, 12, 12);
            g2.setColor(new Color(255, 255, 255, 40));
            g2.drawRoundRect(18, h - 82, 62, 62, 12, 12);
            g2.drawImage(loadLogo(48), 25, h - 75, null);

            // Title
            g2.setFont(displayFont(Font.BOLD, 39));
            String title = "NEBULARPG";
            g2.setColor(new Color(0x0b0d11));
            g2.drawString(title, 93, h - 38);
            g2.setColor(Color.WHITE);
            g2.drawString(title, 91, h - 40);

            g2.setFont(uiFont(Font.PLAIN, 14));
            g2.setColor(new Color(0xf0e6d2));
            g2.drawString("A voxel sandbox adventure", 93, h - 16);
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
