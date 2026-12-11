package cn.dousave.desktop;

import java.awt.Component;
import java.awt.Container;
import java.awt.Window;
import java.awt.image.BufferedImage;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.concurrent.atomic.AtomicReference;
import javax.imageio.ImageIO;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.Timer;

public final class DesktopUiTest {
    public static void main(String[] arguments) throws Exception {
        DesktopApp.configureLook();
        if (arguments.length == 2 && arguments[1].equals("--selection-only")) {
            verifySelectiveSave(Paths.get(arguments[0]));
            return;
        }
        AtomicReference<DesktopApp> reference = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            try {
                DesktopApp app = new DesktopApp();
                reference.set(app);
                app.setSize(940, 840);
                app.setVisible(true);
                ((JTextField) field(app, "directory")).setText("E:\\Downloads\\无水印下载");
                ((JTextArea) field(app, "input")).setText("https://v.douyin.com/RQtMd_5ce00/");
            } catch (Exception error) {
                throw new RuntimeException(error);
            }
        });
        DesktopApp app = reference.get();
        try {
            long deadline = System.currentTimeMillis() + 65000;
            boolean parsed = false;
            while (System.currentTimeMillis() < deadline) {
                AtomicReference<Boolean> visible = new AtomicReference<>(false);
                SwingUtilities.invokeAndWait(() -> {
                    try {
                        visible.set(((JPanel) field(app, "result")).isShowing());
                    } catch (Exception error) {
                        throw new RuntimeException(error);
                    }
                });
                if (visible.get()) {
                    parsed = true;
                    break;
                }
                Thread.sleep(100);
            }
            if (!parsed) {
                throw new AssertionError("Desktop UI did not display parsed result");
            }
            SwingUtilities.invokeAndWait(() -> {
                try {
                    BufferedImage image = new BufferedImage(app.getWidth(), app.getHeight(), BufferedImage.TYPE_INT_RGB);
                    java.awt.Graphics graphics = image.getGraphics();
                    app.paint(graphics);
                    graphics.dispose();
                    ImageIO.write(image, "png", Paths.get(arguments[0]).toFile());
                    button(app, "清空").doClick();
                    if (((JPanel) field(app, "result")).isShowing()) {
                        throw new AssertionError("Results still visible after clearing");
                    }
                    if (!((JTextArea) field(app, "input")).getText().isEmpty()) {
                        throw new AssertionError("Input still contains text after clearing");
                    }
                } catch (Exception error) {
                    throw new RuntimeException(error);
                }
            });
            System.out.println("PASS: UI automatic real-link parse, result controls and clear reset");
        } finally {
            SwingUtilities.invokeAndWait(() -> app.dispatchEvent(new java.awt.event.WindowEvent(app, java.awt.event.WindowEvent.WINDOW_CLOSING)));
        }
        verifySelectiveSave(Paths.get(arguments[0]).resolveSibling("selection-gallery"));
    }

    private static void verifySelectiveSave(Path directory) throws Exception {
        Files.createDirectories(directory);
        AtomicReference<DesktopApp> reference = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            try {
                DesktopApp app = new DesktopApp();
                reference.set(app);
                app.setSize(780, 790);
                app.setVisible(true);
                ((JTextField) field(app, "directory")).setText(directory.toAbsolutePath().toString());
                ((JTextArea) field(app, "input")).setText("https://v.kuaishou.com/KL8pItxY");
            } catch (Exception error) {
                throw new RuntimeException(error);
            }
        });
        DesktopApp app = reference.get();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        try {
            waitFor(() -> {
                JButton open = button(app, "选择图片与实况（7）");
                return open != null && open.isShowing();
            });
            SwingUtilities.invokeAndWait(() -> {
                Timer timer = new Timer(100, event -> {
                    for (Window window : app.getOwnedWindows()) {
                        if (!(window instanceof JDialog) || !window.isShowing()) {
                            continue;
                        }
                        ((Timer) event.getSource()).stop();
                        try {
                            button(window, "全不选").doClick();
                            if (button(window, "保存（0）").isEnabled()) {
                                throw new AssertionError("Empty selection can start downloading");
                            }
                            checkbox(window, "第 2 张图片").doClick();
                            checkbox(window, "第 4 张图片").doClick();
                            button(window, "保存（2）").doClick();
                        } catch (Throwable error) {
                            failure.set(error);
                            window.dispose();
                        }
                    }
                });
                timer.start();
                button(app, "选择图片与实况（7）").doClick();
                timer.stop();
            });
            if (failure.get() != null) {
                throw new AssertionError("Selection dialog failed", failure.get());
            }
            JLabel status = (JLabel) field(app, "status");
            waitFor(() -> status.getText().equals("已保存到本地 · 2 个文件"));
            try (java.util.stream.Stream<Path> paths = Files.list(directory)) {
                java.util.List<Path> files = paths.sorted().toList();
                if (files.size() != 2 || !files.get(0).toString().endsWith("_2.jpg")
                    || !files.get(1).toString().endsWith("_4.jpg")) {
                    throw new AssertionError("Unexpected saved media: " + files);
                }
                if (ImageIO.read(files.get(0).toFile()).getHeight() != 1200
                    || ImageIO.read(files.get(1).toFile()).getHeight() != 1172) {
                    throw new AssertionError("Saved media does not match the selected gallery images");
                }
            }
            System.out.println("PASS: Desktop gallery UI saves only selected original images 2 and 4");
        } finally {
            SwingUtilities.invokeAndWait(() -> app.dispatchEvent(new java.awt.event.WindowEvent(app, java.awt.event.WindowEvent.WINDOW_CLOSING)));
        }
    }

    private static void waitFor(java.util.function.BooleanSupplier condition) throws Exception {
        long deadline = System.currentTimeMillis() + 65000;
        AtomicReference<Boolean> ready = new AtomicReference<>(false);
        while (System.currentTimeMillis() < deadline) {
            SwingUtilities.invokeAndWait(() -> ready.set(condition.getAsBoolean()));
            if (ready.get()) {
                return;
            }
            Thread.sleep(100);
        }
        throw new AssertionError("Timed out waiting for the desktop application");
    }

    private static JCheckBox checkbox(Container parent, String text) {
        for (Component child : parent.getComponents()) {
            if (child instanceof JCheckBox && ((JCheckBox) child).getText().equals(text)) {
                return (JCheckBox) child;
            }
            if (child instanceof Container) {
                JCheckBox found = checkbox((Container) child, text);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static Object field(Object target, String name) throws Exception {
        Field field = DesktopApp.class.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(target);
    }

    private static JButton button(Container parent, String label) {
        for (Component component : parent.getComponents()) {
            if (component instanceof JButton && ((JButton) component).getText().equals(label)) {
                return (JButton) component;
            }
            if (component instanceof Container) {
                JButton found = button((Container) component, label);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }
}
