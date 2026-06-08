package com.bilibili.desktop;

import com.bilibili.BiliApplication;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.concurrent.Worker;
import javafx.scene.image.Image;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonType;
import javafx.scene.layout.BorderPane;
import javafx.scene.text.FontSmoothingType;
import javafx.scene.web.WebEngine;
import javafx.scene.web.WebView;
import javafx.stage.Stage;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.Environment;

import java.awt.AWTException;
import java.awt.MenuItem;
import java.awt.PopupMenu;
import java.awt.SystemTray;
import java.awt.TrayIcon;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.concurrent.CompletableFuture;
import javax.imageio.ImageIO;

public class DesktopWindowApp extends Application {

    /** Largest first so the OS can pick an appropriate title-bar / taskbar size. */
    private static final String[] STAGE_ICON_RESOURCES = {
            "/static/app-window-256.png",
            "/static/app-window-128.png",
            "/static/app-window-64.png",
            "/static/app-window-48.png",
            "/static/app-window-32.png",
            "/static/app-window-24.png",
            "/static/app-window-16.png",
    };

    private static final String[] TRAY_ICON_RESOURCES = {
            "/static/app-tray-16.png",
            "/static/app-tray-24.png",
            "/static/app-window-32.png",
    };

    private ConfigurableApplicationContext spring;
    private Stage primaryStage;
    private TrayIcon trayIcon;
    private volatile boolean exitRequested = false;

    @Override
    public void start(Stage stage) {
        try {
            startApp(stage);
        } catch (Throwable t) {
            DesktopCrashLog.write("DesktopWindowApp.start failed", t);
            showStartupErrorAndExit("应用启动失败", t);
        }
    }

    private void startApp(Stage stage) {
        this.primaryStage = stage;
        // Keep app alive when the main window is hidden to tray.
        Platform.setImplicitExit(false);
        stage.setTitle("哔哩下载");
        applyStageIcons(stage);
        setupSystemTray();
        stage.setOnCloseRequest(event -> {
            if (exitRequested) return;
            event.consume();
            hideToBackground();
        });
        DesktopSingleInstance.startSignalServer(this::showMainWindow);

        WebView webView = new WebView();
        // 半透明文字 + LCD 在 WebView 内易叠影/发虚；灰度抗锯齿更稳（JDK-8311492）
        webView.setFontSmoothingType(FontSmoothingType.GRAY);
        WebEngine engine = webView.getEngine();
        engine.setJavaScriptEnabled(true);

        BorderPane root = new BorderPane(webView);
        stage.setScene(new Scene(root, 1200, 800));
        stage.show();

        // 后台启动 Spring Boot，启动完成后再把 WebView 指向本地地址。
        CompletableFuture<String> future = CompletableFuture.supplyAsync(this::startSpringAndGetUrl);

        // JDK 11 compatible timeout (CompletableFuture.orTimeout is JDK 9+, but Map.of is 9+ too;
        // the project targets Java 11, however some IDE setups may lint against lower levels.
        // Keep it simple and explicit here.)
        CompletableFuture<Void> timeout = new CompletableFuture<>();
        Thread t = new Thread(() -> {
            try {
                Thread.sleep(30_000);
                timeout.complete(null);
            } catch (InterruptedException ignored) {
            }
        }, "spring-start-timeout");
        t.setDaemon(true);
        t.start();

        // 统一处理“启动成功 / 启动超时 / 启动异常”三种结果，避免 UI 卡死。
        future.applyToEither(timeout.thenApply(v -> null), url -> url)
                .whenComplete((url, err) -> Platform.runLater(() -> {
                    if (err != null) {
                        showStartupErrorAndExit("后端启动失败", err);
                        return;
                    }
                    if (url == null) {
                        showStartupErrorAndExit("后端启动超时", null);
                        return;
                    }
                    engine.load(url);
                }));

        engine.getLoadWorker().stateProperty().addListener((obs, oldState, newState) -> {
            if (newState == Worker.State.FAILED) {
                Throwable ex = engine.getLoadWorker().getException();
                showStartupErrorAndExit("页面加载失败", ex);
            }
        });
    }

    private void hideToBackground() {
        if (primaryStage == null) return;
        // 有托盘时隐藏到托盘；无托盘时最小化，保证行为与用户环境兼容。
        if (trayIcon != null) {
            primaryStage.hide();
            trayIcon.displayMessage("哔哩下载", "应用已在后台运行，点击托盘图标可恢复窗口", TrayIcon.MessageType.INFO);
        } else {
            primaryStage.setIconified(true);
        }
    }

    private void showMainWindow() {
        if (primaryStage == null) return;
        Platform.runLater(() -> {
            primaryStage.setOpacity(1);
            primaryStage.show();
            primaryStage.setIconified(false);
            primaryStage.toFront();
            primaryStage.requestFocus();
        });
    }

    private void setupSystemTray() {
        try {
            if (!SystemTray.isSupported()) return;
            SystemTray tray = SystemTray.getSystemTray();
            if (trayIcon != null) return;

            java.awt.Image awtImage = loadTrayImage();
            if (awtImage == null) return;

            // Use native tray popup menu to ensure right-click works reliably on Windows.
            PopupMenu menu = new PopupMenu();
            MenuItem openItem = new MenuItem("Open");
            MenuItem exitItem = new MenuItem("Exit");
            menu.add(openItem);
            menu.add(exitItem);

            trayIcon = new TrayIcon(awtImage, "哔哩下载", menu);
            trayIcon.setImageAutoSize(true);

            openItem.addActionListener(e -> showMainWindow());
            exitItem.addActionListener(e -> {
                exitRequested = true;
                Platform.runLater(() -> {
                    try {
                        if (trayIcon != null) {
                            tray.remove(trayIcon);
                            trayIcon = null;
                        }
                    } catch (Exception ignored) {
                    }
                    Platform.exit();
                });
            });

            trayIcon.addMouseListener(new MouseAdapter() {
                @Override
                public void mouseClicked(MouseEvent e) {
                    if (e.getButton() == MouseEvent.BUTTON1) {
                        showMainWindow();
                        return;
                    }
                }
            });

            tray.add(trayIcon);
        } catch (AWTException ignored) {
            trayIcon = null;
        }
    }

    private void applyStageIcons(Stage stage) {
        boolean any = false;
        for (String path : STAGE_ICON_RESOURCES) {
            try (InputStream in = DesktopWindowApp.class.getResourceAsStream(path)) {
                if (in == null) continue;
                stage.getIcons().add(new Image(in));
                any = true;
            } catch (Exception ignored) {
            }
        }
        if (any) return;
        byte[] fallback = loadLegacyIconBytes();
        if (fallback != null) {
            stage.getIcons().add(new Image(new ByteArrayInputStream(fallback)));
        }
    }

    private java.awt.Image loadTrayImage() {
        for (String path : TRAY_ICON_RESOURCES) {
            try (InputStream in = DesktopWindowApp.class.getResourceAsStream(path)) {
                if (in == null) continue;
                BufferedImage img = ImageIO.read(in);
                if (img != null) return img;
            } catch (Exception ignored) {
            }
        }
        try {
            byte[] bytes = loadLegacyIconBytes();
            if (bytes == null) return null;
            try (ByteArrayInputStream bais = new ByteArrayInputStream(bytes)) {
                BufferedImage decoded = ImageIO.read(bais);
                if (decoded != null) return decoded;
            }
            return java.awt.Toolkit.getDefaultToolkit().createImage(bytes);
        } catch (Exception e) {
            return null;
        }
    }

    /** ICO when generated window/tray PNGs are missing (same file as web favicon). */
    private byte[] loadLegacyIconBytes() {
        return readResourceBytes("/static/app.ico");
    }

    private byte[] readResourceBytes(String path) {
        try (InputStream in = DesktopWindowApp.class.getResourceAsStream(path)) {
            if (in == null) return null;
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int len;
            while ((len = in.read(buf)) != -1) {
                out.write(buf, 0, len);
            }
            return out.toByteArray();
        } catch (Exception e) {
            return null;
        }
    }

    private String startSpringAndGetUrl() {
        // 固定 60001：WebView localStorage 按 origin(含端口) 隔离；单实例避免端口冲突
        spring = new SpringApplicationBuilder(BiliApplication.class)
                .web(WebApplicationType.SERVLET)
                .headless(false)
                .run("--server.port=60001", "--bili.autoOpenBrowser=false");

        Environment env = spring.getEnvironment();
        String portStr = env.getProperty("local.server.port");
        int port = portStr == null ? 8080 : Integer.parseInt(portStr);
        String contextPath = env.getProperty("server.servlet.context-path", "");

        String base = "http://127.0.0.1:" + port + (contextPath == null ? "" : contextPath);
        // With server.servlet.context-path=/bili, the UI is served at /bili/ (index.html).
        return base.endsWith("/") ? base : (base + "/");
    }

    private void showStartupErrorAndExit(String title, Throwable err) {
        String detail = err == null ? "" : (err.getClass().getSimpleName() + ": " + err.getMessage());
        DesktopCrashLog.write(title + (detail.isEmpty() ? "" : (" " + detail)), err);
        Alert alert = new Alert(Alert.AlertType.ERROR,
                detail.isEmpty()
                        ? ("日志：" + DesktopCrashLog.logPath())
                        : (detail + "\n\n日志：" + DesktopCrashLog.logPath()),
                ButtonType.OK);
        alert.setTitle(title);
        alert.setHeaderText(title);
        try {
            alert.showAndWait();
        } finally {
            Platform.exit();
        }
    }

    @Override
    public void stop() {
        try {
            if (trayIcon != null) {
                try {
                    SystemTray.getSystemTray().remove(trayIcon);
                } catch (Exception ignored) {
                }
                trayIcon = null;
            }
            if (spring != null) spring.close();
        } finally {
            Platform.exit();
        }
    }
}

