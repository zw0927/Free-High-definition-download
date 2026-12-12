package cn.dousave.desktop;

import cn.dousave.app.HttpClient;
import cn.dousave.app.ShareLink;
import cn.dousave.app.VideoInfo;
import cn.dousave.app.VideoResolver;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Desktop;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Toolkit;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.StringSelection;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.DefaultListModel;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.Timer;
import javax.swing.UIManager;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import org.json.JSONArray;
import org.json.JSONObject;

public final class DesktopApp extends JFrame {
    private static final Color GREEN = new Color(8, 127, 114);
    private final JTextArea input = new JTextArea(4, 40);
    private final JTextArea body = new JTextArea(6, 40);
    private final JLabel status = new JLabel("等待分享链接或抖音文章口令");
    private final JLabel title = new JLabel();
    private final JLabel metadata = new JLabel();
    private final JTextField directory = new JTextField();
    private final JComboBox<String> quality = new JComboBox<>();
    private final JButton analyze = button("解析", true);
    private final JButton videoButton = button("保存视频", true);
    private final JButton imageButton = button("保存图片", true);
    private final JButton cancelButton = button("取消", false);
    private final JButton biliAccount = button("B站登录", false);
    private final JButton yuanbaoAccount = button("微信视频号登录 · 下载无水印视频", false);
    private BiliLoginDialog loginDialog;
    private final JPanel result = new JPanel();
    private final JProgressBar progress = new JProgressBar();
    private final DefaultListModel<String> historyModel = new DefaultListModel<>();
    private final JList<String> historyList = new JList<>(historyModel);
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final java.util.Properties settings = new java.util.Properties();
    private final Path dataDirectory;
    private final Timer debounce;
    private JSONArray history = new JSONArray();
    private Future<?> task;
    private VideoInfo info;
    private int generation;
    private boolean busy;
    private boolean downloading;

    public static void main(String[] arguments) throws Exception {
        configureLook();
        SwingUtilities.invokeLater(() -> {
            DesktopApp app = new DesktopApp();
            app.setVisible(true);
            if (arguments.length > 0) {
                app.input.setText(String.join(" ", arguments));
            }
        });
    }

    public static void configureLook() {
        System.setProperty("flatlaf.useNativeLibrary", "false");
        com.formdev.flatlaf.FlatLightLaf.setup();
        UIManager.put("Button.arc", 6);
        UIManager.put("Component.arc", 6);
        Font font = new Font("Microsoft YaHei UI", Font.PLAIN, 14);
        for (Object key : UIManager.getDefaults().keySet()) {
            if (UIManager.get(key) instanceof javax.swing.plaf.FontUIResource) {
                UIManager.put(key, new javax.swing.plaf.FontUIResource(font));
            }
        }
    }

    public DesktopApp() {
        super("无水印下载 · Free HD Download");
        String appData = System.getenv("LOCALAPPDATA");
        if (appData == null || appData.isEmpty()) {
            appData = System.getProperty("user.home");
        }
        Path storage = Paths.get(appData, "FreeHDDownload");
        String override = System.getProperty("freehd.dataDirectory", "");
        if (!override.isEmpty()) {
            storage = Paths.get(override);
        }
        try {
            Files.createDirectories(storage);
            Path check = Files.createTempFile(storage, ".write-test-", ".tmp");
            Files.delete(check);
        } catch (Exception error) {
            storage = Paths.get(System.getProperty("user.dir"), "FreeHDDownload-data");
        }
        dataDirectory = storage;
        try {
            Files.createDirectories(dataDirectory.resolve("temp"));
            System.setProperty("java.io.tmpdir", dataDirectory.resolve("temp").toString());
            Path settingsFile = dataDirectory.resolve("settings.properties");
            if (Files.exists(settingsFile)) {
                try (java.io.InputStream stream = Files.newInputStream(settingsFile)) {
                    settings.load(stream);
                }
            }
        } catch (Exception error) {
            status.setText("无法读取设置，将使用默认目录");
        }
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        setMinimumSize(new Dimension(780, 680));
        setSize(940, 860);
        setLocationRelativeTo(null);
        debounce = new Timer(900, event -> resolve());
        debounce.setRepeats(false);
        buildUi();
        readHistory();
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent event) {
                if (downloading) {
                    int answer = JOptionPane.showConfirmDialog(DesktopApp.this, "下载尚未结束，取消下载并退出？", "退出", JOptionPane.YES_NO_OPTION);
                    if (answer != JOptionPane.YES_OPTION) {
                        return;
                    }
                }
                debounce.stop();
                if (loginDialog != null) {
                    loginDialog.dispose();
                }
                worker.shutdownNow();
                dispose();
            }
        });
    }

    private void buildUi() {
        JPanel content = new JPanel();
        content.setLayout(new BoxLayout(content, BoxLayout.Y_AXIS));
        content.setBorder(BorderFactory.createEmptyBorder(24, 28, 24, 28));
        content.setBackground(new Color(246, 248, 250));
        JPanel heading = new JPanel(new BorderLayout(12, 0));
        heading.setOpaque(false);
        JLabel brand = new JLabel("无水印下载");
        brand.setFont(brand.getFont().deriveFont(Font.BOLD, 27));
        brand.setForeground(GREEN);
        heading.add(brand, BorderLayout.WEST);
        heading.add(new JLabel("WINDOWS  /  1.3.3", JLabel.RIGHT), BorderLayout.EAST);
        content.add(heading);
        content.add(Box.createVerticalStrut(22));
        content.add(new JLabel("分享链接 / 文章口令"));
        content.add(Box.createVerticalStrut(8));
        input.setLineWrap(true);
        input.setWrapStyleWord(true);
        input.setMargin(new Insets(12, 12, 12, 12));
        input.setName("shareInput");
        input.setToolTipText("粘贴抖音、小红书、B站、微信视频号或快手的完整分享内容");
        content.add(new JScrollPane(input));
        JPanel actions = flow();
        JButton paste = button("粘贴", false);
        paste.addActionListener(event -> {
            try {
                Object value = Toolkit.getDefaultToolkit().getSystemClipboard().getData(DataFlavor.stringFlavor);
                input.setText(value.toString());
            } catch (Exception error) {
                message("剪贴板没有可用的文字");
            }
        });
        JButton clear = button("清空", false);
        clear.addActionListener(event -> {
            if (downloading) {
                return;
            }
            input.setText("");
            status.setText("等待分享链接或抖音文章口令");
        });
        analyze.addActionListener(event -> resolve());
        actions.add(paste);
        actions.add(clear);
        actions.add(analyze);
        biliAccount.addActionListener(event -> manageBiliAccount());
        updateBiliAccount();
        actions.add(biliAccount);
        yuanbaoAccount.addActionListener(event -> manageYuanbaoAccount());
        actions.add(yuanbaoAccount);
        content.add(actions);
        directory.setEditable(false);
        directory.setText(settings.getProperty("directory", Paths.get(System.getProperty("user.home"), "Downloads", "无水印下载").toString()));
        JPanel location = new JPanel(new BorderLayout(10, 0));
        location.setOpaque(false);
        location.add(new JLabel("保存到"), BorderLayout.WEST);
        location.add(directory, BorderLayout.CENTER);
        JButton choose = button("选择目录", false);
        choose.addActionListener(event -> {
            JFileChooser chooser = new JFileChooser(directory.getText());
            chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
            if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
                directory.setText(chooser.getSelectedFile().getAbsolutePath());
                settings.setProperty("directory", directory.getText());
                try (java.io.OutputStream stream = Files.newOutputStream(dataDirectory.resolve("settings.properties"))) {
                    settings.store(stream, "Free HD Download");
                } catch (Exception error) {
                    message("无法保存目录设置：" + error.getMessage());
                }
            }
        });
        location.add(choose, BorderLayout.EAST);
        content.add(location);
        content.add(Box.createVerticalStrut(12));
        status.setBorder(BorderFactory.createEmptyBorder(5, 0, 5, 0));
        content.add(status);
        result.setLayout(new BoxLayout(result, BoxLayout.Y_AXIS));
        result.setOpaque(false);
        title.setFont(title.getFont().deriveFont(Font.BOLD, 18));
        title.setAlignmentX(0);
        title.setMaximumSize(new Dimension(Integer.MAX_VALUE, 96));
        metadata.setAlignmentX(0);
        result.add(title);
        result.add(metadata);
        result.add(Box.createVerticalStrut(10));
        body.setEditable(false);
        body.setLineWrap(true);
        body.setWrapStyleWord(true);
        body.setMargin(new Insets(10, 10, 10, 10));
        result.add(new JScrollPane(body));
        result.add(Box.createVerticalStrut(10));
        result.add(quality);
        JPanel saveActions = flow();
        videoButton.addActionListener(event -> download(false));
        imageButton.addActionListener(event -> download(true));
        JButton copy = button("复制文案", false);
        copy.addActionListener(event -> {
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(exportText()), null);
            status.setText("文案已复制");
        });
        JButton text = button("保存 TXT", false);
        text.addActionListener(event -> saveText());
        saveActions.add(videoButton);
        saveActions.add(imageButton);
        saveActions.add(copy);
        saveActions.add(text);
        result.add(saveActions);
        for (Component component : result.getComponents()) {
            if (component instanceof javax.swing.JComponent) {
                ((javax.swing.JComponent) component).setAlignmentX(0);
            }
        }
        result.setVisible(false);
        content.add(result);
        JPanel transfer = new JPanel(new BorderLayout(10, 0));
        transfer.setOpaque(false);
        progress.setVisible(false);
        cancelButton.setVisible(false);
        cancelButton.addActionListener(event -> {
            if (task != null && downloading) {
                task.cancel(true);
                status.setText("正在取消，请等待临时文件清理");
                cancelButton.setEnabled(false);
                worker.submit(() -> SwingUtilities.invokeLater(() -> {
                    if (downloading) {
                        finishDownload("已取消");
                    }
                }));
            }
        });
        transfer.add(progress, BorderLayout.CENTER);
        transfer.add(cancelButton, BorderLayout.EAST);
        content.add(transfer);
        content.add(Box.createVerticalStrut(16));
        JPanel recent = new JPanel(new BorderLayout());
        recent.setOpaque(false);
        recent.add(new JLabel("最近下载"), BorderLayout.WEST);
        JButton clearHistory = button("清空记录", false);
        clearHistory.addActionListener(event -> {
            history = new JSONArray();
            writeHistory();
            renderHistory();
            if (!busy) {
                status.setText("记录已清空，本地文件保留");
            }
        });
        recent.add(clearHistory, BorderLayout.EAST);
        content.add(recent);
        historyList.setVisibleRowCount(3);
        historyList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        content.add(new JScrollPane(historyList));
        JPanel files = flow();
        JButton open = button("打开文件", false);
        open.addActionListener(event -> openHistory());
        JButton folder = button("打开下载目录", false);
        folder.addActionListener(event -> {
            String destination = directory.getText();
            try {
                openDownloadFolder(Paths.get(destination));
            } catch (Exception error) {
                JTextField directoryPath = new JTextField(destination, 35);
                directoryPath.setEditable(false);
                Object[] dialogContent = new Object[] {"无法打开下载目录。可复制下方路径到资源管理器。", directoryPath};
                JOptionPane.showMessageDialog(this, dialogContent, "无水印下载", JOptionPane.INFORMATION_MESSAGE);
            }
        });
        files.add(open);
        files.add(folder);
        content.add(files);
        JLabel footer = new JLabel("抖音 · 小红书 · B站 · 微信视频号 · 快手     /     Free HD Download · 开源桌面版");
        footer.setForeground(new Color(105, 115, 124));
        content.add(footer);
        for (java.awt.Component component : content.getComponents()) {
            if (component instanceof javax.swing.JComponent) {
                ((javax.swing.JComponent) component).setAlignmentX(0);
                Dimension preferred = component.getPreferredSize();
                component.setMaximumSize(new Dimension(Integer.MAX_VALUE, preferred.height));
            }
        }
        result.setMaximumSize(new Dimension(Integer.MAX_VALUE, 370));
        content.add(Box.createVerticalGlue());
        JScrollPane page = new JScrollPane(content);
        page.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        page.getVerticalScrollBar().setUnitIncrement(18);
        setContentPane(page);
        input.getDocument().addDocumentListener(new DocumentListener() {
            public void insertUpdate(DocumentEvent event) { changed(); }
            public void removeUpdate(DocumentEvent event) { changed(); }
            public void changedUpdate(DocumentEvent event) { changed(); }
        });
    }

    static void openDownloadFolder(Path directory) throws IOException {
        Path path = directory.toAbsolutePath().normalize();
        Files.createDirectories(path);
        String windowsDirectory = System.getenv("SystemRoot");
        if (windowsDirectory == null || windowsDirectory.isBlank()) {
            throw new IOException("找不到 Windows 资源管理器");
        }
        Path explorer = Paths.get(windowsDirectory, "explorer.exe");
        String folder = path.toString();
        if (path.equals(path.getRoot())) {
            folder += ".";
        }
        // Explorer treats an unquoted comma as an argument separator.
        new ProcessBuilder(explorer.toString(), "\"" + folder + "\"").start();
    }

    private void changed() {
        if (downloading) {
            return;
        }
        generation += 1;
        if (task != null) {
            task.cancel(true);
        }
        info = null;
        result.setVisible(false);
        status.setText("等待分享链接或抖音文章口令");
        busy = false;
        analyze.setEnabled(true);
        debounce.stop();
        if (!input.getText().trim().isEmpty()) {
            debounce.restart();
        }
        revalidate();
    }

    private void resolve() {
        if (downloading || !yuanbaoAccount.isEnabled() || input.getText().trim().isEmpty()) {
            return;
        }
        debounce.stop();
        generation += 1;
        int token = generation;
        if (task != null) {
            task.cancel(true);
        }
        String share = input.getText();
        String cookie = settings.getProperty("biliCookie", "");
        busy = true;
        info = null;
        result.setVisible(false);
        analyze.setEnabled(false);
        status.setText("正在解析作品…");
        task = worker.submit(() -> {
            try {
                String link = ShareLink.parseInput(share);
                String channelsSession = "";
                if (ShareLink.platform(link).equals("微信视频号")) {
                    channelsSession = YuanbaoBrowser.session(dataDirectory);
                }
                VideoInfo parsed = new VideoResolver(cookie).resolve(link, channelsSession);
                SwingUtilities.invokeLater(() -> {
                    if (generation != token) {
                        return;
                    }
                    info = parsed;
                    title.setText("<html>" + html(parsed.title) + "</html>");
                    String type = "视频";
                    if (parsed.variants.isEmpty()) {
                        type = "图文";
                    }
                    if (parsed.article) {
                        type = "文章";
                    }
                    metadata.setText(parsed.platform + " · " + parsed.author + " · " + type);
                    body.setText(parsed.description);
                    body.setCaretPosition(0);
                    quality.removeAllItems();
                    for (VideoInfo.Variant variant : parsed.variants) {
                        quality.addItem(variant.label());
                    }
                    quality.setVisible(!parsed.variants.isEmpty());
                    videoButton.setVisible(!parsed.variants.isEmpty());
                    videoButton.setText("保存视频");
                    if (parsed.biliParts.size() > 1) {
                        videoButton.setText("选择分P并保存（" + parsed.biliParts.size() + "）");
                    }
                    imageButton.setVisible(!parsed.images.isEmpty());
                    imageButton.setText("保存图片（" + parsed.images.size() + "）");
                    if (parsed.hasMotion()) {
                        imageButton.setText("保存静态照片和动态视频（" + parsed.images.size() + " 项）");
                    }
                    int gallerySize = parsed.galleryChoices().size();
                    if (gallerySize > 1) {
                        imageButton.setText("选择图片与实况（" + gallerySize + "）");
                    }
                    result.setVisible(true);
                    busy = false;
                    analyze.setEnabled(true);
                    status.setText("已获取作品");
                    if (!parsed.qualityMessage.isEmpty()) {
                        status.setText(parsed.qualityMessage);
                    }
                    if (!parsed.galleryNotice().isEmpty()) {
                        status.setText(parsed.galleryNotice());
                    }
                    revalidate();
                });
            } catch (Exception error) {
                SwingUtilities.invokeLater(() -> {
                    if (generation == token) {
                        busy = false;
                        analyze.setEnabled(true);
                        status.setText("解析失败：" + error.getMessage());
                    }
                });
            }
        });
        Timer timeout = new Timer(60000, event -> {
            if (generation == token && busy && !downloading) {
                generation += 1;
                task.cancel(true);
                busy = false;
                analyze.setEnabled(true);
                status.setText("解析超时，请检查网络后重试");
            }
        });
        timeout.setRepeats(false);
        timeout.start();
    }

    private void download(boolean images) {
        if (info == null || busy) {
            return;
        }
        VideoInfo selected = info;
        List<VideoInfo.GalleryEntry> gallery = null;
        Set<Integer> parts = null;
        if (images) {
            gallery = selected.images;
            if (selected.galleryChoices().size() > 1) {
                Set<Integer> positions = chooseMedia(selected, true);
                if (positions.isEmpty()) {
                    return;
                }
                gallery = selected.selectedGallery(positions);
            }
        } else if (selected.biliParts.size() > 1) {
            parts = chooseMedia(selected, false);
            if (parts.isEmpty()) {
                return;
            }
        }
        if (selected != info || busy) {
            return;
        }
        startDownload(selected, gallery, parts);
    }

    private Set<Integer> chooseMedia(VideoInfo selected, boolean images) {
        List<VideoInfo.GalleryChoice> gallery = selected.galleryChoices();
        int count = selected.biliParts.size();
        if (images) {
            count = gallery.size();
        }
        JPanel list = new JPanel();
        list.setLayout(new BoxLayout(list, BoxLayout.Y_AXIS));
        List<JCheckBox> checks = new ArrayList<>();
        List<JLabel> previews = new ArrayList<>();
        for (int index = 0; index < count; index++) {
            JPanel item = new JPanel(new BorderLayout(10, 0));
            item.setBorder(BorderFactory.createEmptyBorder(4, 8, 4, 8));
            JCheckBox check = new JCheckBox();
            if (images) {
                VideoInfo.GalleryChoice picture = gallery.get(index);
                JLabel preview = new JLabel();
                preview.setHorizontalAlignment(JLabel.CENTER);
                preview.setPreferredSize(new Dimension(56, 56));
                preview.setBackground(new Color(225, 233, 235));
                preview.setOpaque(true);
                item.add(preview, BorderLayout.WEST);
                previews.add(preview);
                check.setText(picture.label());
                check.setSelected(true);
            } else {
                VideoInfo.BiliPart part = selected.biliParts.get(index);
                check.setText("<html><div style='width:250px'>" + html(part.label()) + "</div></html>");
                check.setToolTipText("<html>" + html(part.label()) + "</html>");
                check.setSelected(part.number == selected.biliPage);
            }
            item.add(check, BorderLayout.CENTER);
            item.setMaximumSize(new Dimension(Integer.MAX_VALUE, item.getPreferredSize().height));
            list.add(item);
            checks.add(check);
        }
        JScrollPane scroll = new JScrollPane(list);
        scroll.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        int height = Math.min(list.getPreferredSize().height + 8, Math.min(440, getHeight() / 2));
        scroll.setPreferredSize(new Dimension(430, height));
        JButton selectAll = button("全选", false);
        JButton save = button("保存", true);
        JButton close = button("取消", false);
        JPanel header = flow();
        header.add(selectAll);
        if (!images) {
            header.add(new JLabel("其他分P使用各自最高可用画质"));
        }
        JPanel content = new JPanel(new BorderLayout(0, 8));
        content.add(header, BorderLayout.NORTH);
        content.add(scroll, BorderLayout.CENTER);
        JOptionPane pane = new JOptionPane(content, JOptionPane.PLAIN_MESSAGE, JOptionPane.DEFAULT_OPTION,
            null, new Object[] {save, close});
        JDialog dialog = pane.createDialog(this, "选择要保存的内容");
        Set<Integer> selectedItems = new LinkedHashSet<>();
        save.addActionListener(event -> {
            for (int index = 0; index < checks.size(); index++) {
                if (checks.get(index).isSelected()) {
                    if (images) {
                        selectedItems.add(gallery.get(index).position);
                    } else {
                        selectedItems.add(selected.biliParts.get(index).number);
                    }
                }
            }
            dialog.dispose();
        });
        close.addActionListener(event -> dialog.dispose());
        Runnable update = () -> {
            int checked = 0;
            for (JCheckBox check : checks) {
                if (check.isSelected()) {
                    checked += 1;
                }
            }
            save.setEnabled(checked > 0);
            save.setText("保存（" + checked + "）");
            selectAll.setText("全选");
            if (checked == checks.size()) {
                selectAll.setText("全不选");
            }
        };
        for (JCheckBox check : checks) {
            check.addItemListener(event -> update.run());
        }
        selectAll.addActionListener(event -> {
            boolean select = selectAll.getText().equals("全选");
            for (JCheckBox check : checks) {
                check.setSelected(select);
            }
        });
        update.run();
        dialog.getRootPane().setDefaultButton(save);
        SwingWorker<Void, Void> loading = null;
        if (images) {
            loading = new SwingWorker<Void, Void>() {
                @Override
                protected Void doInBackground() {
                    for (int index = 0; index < gallery.size() && !isCancelled(); index++) {
                        String url = gallery.get(index).preview;
                        if (url.isEmpty()) {
                            continue;
                        }
                        try {
                            ImageIcon image = mediaPreview(url, selected.referer);
                            JLabel target = previews.get(index);
                            SwingUtilities.invokeLater(() -> {
                                if (dialog.isShowing()) {
                                    target.setIcon(image);
                                }
                            });
                        } catch (InterruptedException cancelled) {
                            break;
                        } catch (Exception ignored) {
                            // The numbered option remains available if its preview cannot load.
                        }
                    }
                    return null;
                }
            };
            loading.execute();
        }
        try {
            dialog.setVisible(true);
        } finally {
            if (loading != null) {
                loading.cancel(true);
            }
            dialog.dispose();
        }
        return selectedItems;
    }

    private static ImageIcon mediaPreview(String url, String referer) throws Exception {
        byte[] bytes = HttpClient.imagePreview(url, referer);
        try (javax.imageio.stream.MemoryCacheImageInputStream input = new javax.imageio.stream.MemoryCacheImageInputStream(
            new java.io.ByteArrayInputStream(bytes))) {
            java.util.Iterator<javax.imageio.ImageReader> readers = javax.imageio.ImageIO.getImageReaders(input);
            if (!readers.hasNext()) {
                return null;
            }
            javax.imageio.ImageReader reader = readers.next();
            try {
                reader.setInput(input, true, true);
                int longest = Math.max(reader.getWidth(0), reader.getHeight(0));
                int sample = Math.max(1, longest / 168);
                javax.imageio.ImageReadParam parameters = reader.getDefaultReadParam();
                parameters.setSourceSubsampling(sample, sample, 0, 0);
                java.awt.Image image = reader.read(0, parameters);
                int width = image.getWidth(null);
                int height = image.getHeight(null);
                int side = Math.max(width, height);
                return new ImageIcon(image.getScaledInstance(Math.max(1, width * 54 / side),
                    Math.max(1, height * 54 / side), java.awt.Image.SCALE_SMOOTH));
            } finally {
                reader.dispose();
            }
        }
    }

    private void startDownload(VideoInfo selected, List<VideoInfo.GalleryEntry> gallery, Set<Integer> parts) {
        int selectedQuality = quality.getSelectedIndex();
        Path destination = Paths.get(directory.getText());
        String cookie = settings.getProperty("biliCookie", "");
        busy = true;
        downloading = true;
        input.setEditable(false);
        analyze.setEnabled(false);
        videoButton.setEnabled(false);
        imageButton.setEnabled(false);
        progress.setVisible(true);
        progress.setIndeterminate(true);
        cancelButton.setEnabled(true);
        cancelButton.setVisible(true);
        task = worker.submit(() -> {
            String outcome;
            try {
                if (parts != null && !(parts.size() == 1 && parts.contains(selected.biliPage))) {
                    outcome = saveBiliParts(selected, selectedQuality, parts, destination, cookie);
                } else {
                    DesktopDownload.DownloadResult result;
                    if (gallery == null) {
                        result = DesktopDownload.saveDetailed(selected, selectedQuality, false, destination, this::updateTransfer);
                    } else {
                        result = DesktopDownload.saveGallery(selected, gallery, destination, this::updateTransfer);
                    }
                    SwingUtilities.invokeLater(() -> {
                        for (Path path : result.files) {
                            addHistory(selected.title, path);
                        }
                    });
                    if (result.files.isEmpty() && !result.failures.isEmpty()) {
                        outcome = "下载失败 · " + result.failures.size() + " 个文件未保存（" + result.failures.get(0) + "）";
                    } else {
                        outcome = "已保存到本地 · " + result.files.size() + " 个文件";
                        if (result.silentMotionCount > 0) {
                            outcome += "；" + result.silentMotionCount + " 段实况源无音轨，已静音保存";
                        }
                        if (!result.failures.isEmpty()) {
                            outcome += "；" + result.failures.size() + " 个文件失败（" + result.failures.get(0) + "）";
                        }
                    }
                }
            } catch (CancellationException error) {
                outcome = "已取消；已完成的图片保留";
            } catch (Exception error) {
                outcome = "下载失败：" + error.getMessage();
            }
            String message = outcome;
            SwingUtilities.invokeLater(() -> {
                finishDownload(message);
            });
        });
    }

    private void updateTransfer(String message) {
        SwingUtilities.invokeLater(() -> status.setText(message));
    }

    private String saveBiliParts(VideoInfo current, int quality, Set<Integer> parts, Path destination, String cookie) {
        VideoResolver resolver = new VideoResolver(cookie);
        VideoResolver.BiliWork work = null;
        Exception metadataFailure = null;
        int saved = 0;
        int failed = 0;
        String firstFailure = "";
        for (int part : parts) {
            if (Thread.currentThread().isInterrupted()) {
                return "已取消 · 已保存 " + saved + " 段视频";
            }
            try {
                updateTransfer("正在准备 P" + part);
                VideoInfo item = current;
                int itemQuality = quality;
                if (part != current.biliPage) {
                    if (metadataFailure != null) {
                        throw metadataFailure;
                    }
                    if (work == null) {
                        try {
                            work = resolver.openBiliVideo(current.biliVideoId);
                        } catch (Exception error) {
                            metadataFailure = error;
                            throw error;
                        }
                    }
                    item = work.resolvePart(part);
                    itemQuality = 0;
                }
                String itemTitle = item.title;
                Path path = DesktopDownload.savePart(item, itemQuality, destination, this::updateTransfer);
                SwingUtilities.invokeLater(() -> addHistory(itemTitle, path));
                saved += 1;
            } catch (Exception error) {
                if (error instanceof CancellationException || error instanceof InterruptedException || Thread.currentThread().isInterrupted()) {
                    return "已取消 · 已保存 " + saved + " 段视频";
                }
                failed += 1;
                if (failed == 1) {
                    firstFailure = "P" + part + " · " + error.getMessage();
                }
            }
        }
        String outcome = "已保存 " + saved + " 段视频";
        if (failed > 0) {
            outcome += "（" + failed + " 段失败，" + firstFailure + "）";
        }
        return outcome;
    }

    private void updateBiliAccount() {
        biliAccount.setText("B站登录");
        if (!settings.getProperty("biliCookie", "").isEmpty()) {
            biliAccount.setText("B站已登录");
        }
    }

    private void manageYuanbaoAccount() {
        if (busy) {
            message("请等待当前任务完成");
            return;
        }
        Object[] options = new Object[] {"打开元宝登录", "清除本机登录", "取消"};
        int choice = JOptionPane.showOptionDialog(this, "视频号使用本机的腾讯元宝登录状态。", "微信视频号登录",
            JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE, null, options, options[0]);
        if (choice != 0 && choice != 1) {
            return;
        }
        String command = "login";
        if (choice == 1) {
            command = "clear";
        }
        String action = command;
        yuanbaoAccount.setEnabled(false);
        worker.execute(() -> {
            try {
                boolean completed = YuanbaoBrowser.manage(dataDirectory, action);
                SwingUtilities.invokeLater(() -> {
                    yuanbaoAccount.setEnabled(true);
                    if (!completed || !isDisplayable()) {
                        return;
                    }
                    if (action.equals("clear")) {
                        status.setText("已清除本机腾讯元宝登录");
                    } else {
                        status.setText("元宝登录已保存，可以粘贴视频号分享链接");
                        try {
                            String current = ShareLink.parseInput(input.getText());
                            if (ShareLink.platform(current).equals("微信视频号")) {
                                resolve();
                            }
                        } catch (IllegalArgumentException ignored) {
                            // The current input need not contain a share link.
                        }
                    }
                });
            } catch (Exception error) {
                SwingUtilities.invokeLater(() -> {
                    yuanbaoAccount.setEnabled(true);
                    if (isDisplayable()) {
                        message(error.getMessage());
                    }
                });
            }
        });
    }

    private void manageBiliAccount() {
        if (busy) {
            message("请等待当前任务完成");
            return;
        }
        if (!settings.getProperty("biliCookie", "").isEmpty()) {
            Object[] options = new Object[] {"重新登录", "退出登录", "取消"};
            int choice = JOptionPane.showOptionDialog(this, "管理B站登录状态", "B站账号",
                JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE, null, options, options[0]);
            if (choice < 0 || choice == 2) {
                return;
            }
            if (!storeBiliCookie("")) {
                return;
            }
            changed();
            if (choice == 1) {
                return;
            }
        }
        if (loginDialog != null && loginDialog.isDisplayable()) {
            loginDialog.toFront();
            return;
        }
        loginDialog = new BiliLoginDialog(this, cookie -> {
            if (storeBiliCookie(cookie)) {
                status.setText("B站登录成功，正在刷新可用画质");
                if (!input.getText().trim().isEmpty()) {
                    resolve();
                }
            }
        });
        loginDialog.setVisible(true);
    }

    private boolean storeBiliCookie(String cookie) {
        settings.setProperty("biliCookie", cookie);
        updateBiliAccount();
        try (java.io.OutputStream stream = Files.newOutputStream(dataDirectory.resolve("settings.properties"))) {
            settings.store(stream, "Free HD Download");
            return true;
        } catch (Exception error) {
            message("无法保存B站登录状态，请检查应用数据目录权限");
            return false;
        }
    }

    private void finishDownload(String message) {
        busy = false;
        downloading = false;
        input.setEditable(true);
        analyze.setEnabled(true);
        videoButton.setEnabled(true);
        imageButton.setEnabled(true);
        progress.setVisible(false);
        cancelButton.setVisible(false);
        status.setText(message);
    }

    private String exportText() {
        if (info == null) {
            return "";
        }
        if (info.title.equals(info.description)) {
            return info.title;
        }
        return info.title + "\n\n" + info.description;
    }

    private void saveText() {
        if (info == null) {
            return;
        }
        JFileChooser chooser = new JFileChooser(directory.getText());
        chooser.setSelectedFile(new java.io.File(DesktopDownload.safeName(info.title) + ".txt"));
        if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        Path target = chooser.getSelectedFile().toPath();
        if (Files.exists(target)) {
            if (JOptionPane.showConfirmDialog(this, "文件已存在，覆盖？", "保存 TXT", JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) {
                return;
            }
        }
        try {
            Files.write(target, exportText().getBytes(StandardCharsets.UTF_8));
            addHistory(info.title, target);
            status.setText("文字已保存");
        } catch (Exception error) {
            message("保存失败：" + error.getMessage());
        }
    }

    private void addHistory(String title, Path path) {
        JSONArray updated = new JSONArray();
        updated.put(new JSONObject().put("title", title).put("path", path.toAbsolutePath().toString()));
        for (int index = 0; index < Math.min(history.length(), 49); index++) {
            updated.put(history.optJSONObject(index));
        }
        history = updated;
        writeHistory();
        renderHistory();
    }

    private void readHistory() {
        try {
            Path path = dataDirectory.resolve("history.json");
            if (Files.exists(path)) {
                history = new JSONArray(new String(Files.readAllBytes(path), StandardCharsets.UTF_8));
            }
        } catch (Exception ignored) {
            status.setText("下载记录无法读取，仍可正常下载");
        }
        renderHistory();
    }

    private void writeHistory() {
        try {
            Files.createDirectories(dataDirectory);
            Path temporary = dataDirectory.resolve("history.tmp");
            Files.write(temporary, history.toString(2).getBytes(StandardCharsets.UTF_8));
            Files.move(temporary, dataDirectory.resolve("history.json"), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        } catch (Exception error) {
            message("无法保存下载记录：" + error.getMessage());
        }
    }

    private void renderHistory() {
        historyModel.clear();
        for (int index = 0; index < history.length(); index++) {
            JSONObject item = history.optJSONObject(index);
            if (item != null) {
                historyModel.addElement(item.optString("title").replace('\n', ' ') + "  ·  " + item.optString("path"));
            }
        }
    }

    private void openHistory() {
        int selected = historyList.getSelectedIndex();
        if (selected < 0) {
            message("请先选择一条下载记录");
            return;
        }
        try {
            Desktop.getDesktop().open(Paths.get(history.getJSONObject(selected).getString("path")).toFile());
        } catch (Exception error) {
            message("文件已移动、删除或没有关联的打开程序");
        }
    }

    private void message(String text) {
        JOptionPane.showMessageDialog(this, text, "无水印下载", JOptionPane.INFORMATION_MESSAGE);
    }

    private static String html(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\n", "<br>");
    }

    private static JPanel flow() {
        JPanel panel = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 8));
        panel.setOpaque(false);
        return panel;
    }

    private static JButton button(String label, boolean primary) {
        JButton button = new JButton(label);
        button.setFocusPainted(false);
        button.setMargin(new Insets(9, 16, 9, 16));
        if (primary) {
            button.setForeground(GREEN);
            button.setFont(button.getFont().deriveFont(Font.BOLD));
        }
        return button;
    }
}
