package cn.dousave.desktop;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.concurrent.TimeUnit;

final class YuanbaoBrowser {
    private YuanbaoBrowser() {}

    static String session(Path dataDirectory) throws Exception {
        Path profile = dataDirectory.resolve("yuanbao-profile");
        if (!Files.isDirectory(profile)) {
            return "";
        }
        return run(profile, "session");
    }

    static boolean manage(Path dataDirectory, String action) throws Exception {
        Path profile = dataDirectory.resolve("yuanbao-profile");
        if (action.equals("clear") && !Files.isDirectory(profile)) {
            return true;
        }
        return run(profile, action).equals("completed");
    }

    private static String run(Path profile, String action) throws Exception {
        Path app = Paths.get(DesktopApp.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        Path helper = app.resolveSibling("YuanbaoLogin.exe");
        if (!Files.isRegularFile(helper)) {
            throw new IllegalStateException("找不到视频号登录组件，请使用完整的 Windows 应用包");
        }
        Process process = new ProcessBuilder(helper.toString(), action, profile.toAbsolutePath().toString())
            .redirectError(ProcessBuilder.Redirect.DISCARD).start();
        try (InputStream output = process.getInputStream()) {
            long timeout = 20;
            if (action.equals("login")) {
                timeout = 600;
            }
            if (!process.waitFor(timeout, TimeUnit.SECONDS)) {
                throw new IllegalStateException("腾讯元宝登录窗口等待超时，请重试");
            }
            if (process.exitValue() == 2) {
                return "";
            }
            if (process.exitValue() != 0) {
                throw new IllegalStateException("无法打开腾讯元宝登录组件，请检查 Microsoft Edge WebView2 Runtime");
            }
            if (action.equals("session")) {
                return new String(output.readAllBytes(), StandardCharsets.UTF_8).trim();
            }
            return "completed";
        } finally {
            if (process.isAlive()) {
                process.destroyForcibly();
            }
        }
    }
}
