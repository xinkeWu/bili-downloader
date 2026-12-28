package com.bilibili.desktop;

import com.bilibili.BiliApplication;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.concurrent.Worker;
import javafx.scene.image.Image;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Label;
import javafx.scene.layout.VBox;
import javafx.geometry.Pos;
import javafx.scene.layout.BorderPane;
import javafx.scene.text.FontSmoothingType;
import javafx.scene.web.WebEngine;
import javafx.scene.web.WebView;
import javafx.stage.Stage;
import javafx.stage.Popup;
import javafx.stage.StageStyle;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.Environment;

import java.awt.AWTException;
import java.awt.MenuItem;
import java.awt.PopupMenu;
import java.awt.Font;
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
    private Popup trayPopup;
    private Stage trayPopupOwner;
    private final OutsideClickWatcher outsideClickWatcher = new OutsideClickWatcher();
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

            Label openItem = new Label("打开");
            Label exitItem = new Label("退出");
            VBox menu = new VBox(openItem, exitItem);
            menu.setAlignment(Pos.CENTER_LEFT);
            menu.setStyle("-fx-background-color: #171717; -fx-background-radius: 9; -fx-padding: 5; -fx-spacing: 1; -fx-effect: dropshadow(gaussian, rgba(0,0,0,.4), 12, 0.18, 0, 3);");
            for (Label item : new Label[]{openItem, exitItem}) {
                item.setMinWidth(112); item.setPrefHeight(32);
                item.setStyle("-fx-text-fill: white; -fx-font-size: 13px; -fx-padding: 0 10; -fx-background-radius: 6; -fx-cursor: hand;");
                item.setOnMouseEntered(e -> item.setStyle("-fx-text-fill: white; -fx-font-size: 13px; -fx-padding: 0 10; -fx-background-radius: 6; -fx-background-color: #343434; -fx-cursor: hand;"));
                item.setOnMouseExited(e -> item.setStyle("-fx-text-fill: white; -fx-font-size: 13px; -fx-padding: 0 10; -fx-background-radius: 6; -fx-cursor: hand;"));
            }
            trayPopup = new Popup();
            trayPopup.getContent().add(menu);
            trayPopup.setAutoHide(true);
            trayPopup.setAutoFix(true);
            trayPopup.setHideOnEscape(true);
            trayPopup.setOnHidden(event -> outsideClickWatcher.stop());
            trayPopupOwner = new Stage(StageStyle.UTILITY);
            trayPopupOwner.setOpacity(0);
            trayPopupOwner.setWidth(1);
            trayPopupOwner.setHeight(1);
            trayPopupOwner.setX(-100);
            trayPopupOwner.setY(-100);
            trayPopupOwner.focusedProperty().addListener((obs, wasFocused, isFocused) -> {
                if (!isFocused && trayPopup != null && trayPopup.isShowing()) trayPopup.hide();
            });
            trayPopupOwner.show();
            trayPopupOwner.toBack();
            primaryStage.focusedProperty().addListener((obs, wasFocused, isFocused) -> {
                if (!isFocused && trayPopup != null && trayPopup.isShowing()) trayPopup.hide();
            });
            trayIcon = new TrayIcon(awtImage, "哔哩下载");
            trayIcon.setImageAutoSize(true);

            openItem.setOnMouseClicked(e -> { trayPopup.hide(); showMainWindow(); });
            exitItem.setOnMouseClicked(e -> { trayPopup.hide(); exitRequested = true; Platform.exit(); });

            trayIcon.addMouseListener(new MouseAdapter() {
                @Override
                public void mouseClicked(MouseEvent e) {
                    if (e.getButton() == MouseEvent.BUTTON3) {
                        final double awtX = e.getXOnScreen();
                        final double awtY = e.getYOnScreen();
                        Platform.runLater(() -> {
                            if (trayPopup == null || trayPopupOwner == null || trayIcon == null) return;
                            double scaleX = 1.0;
                            double scaleY = 1.0;
                            try {
                                java.awt.GraphicsConfiguration config = java.awt.GraphicsEnvironment
                                        .getLocalGraphicsEnvironment().getDefaultScreenDevice().getDefaultConfiguration();
                                scaleX = config.getDefaultTransform().getScaleX();
                                scaleY = config.getDefaultTransform().getScaleY();
                            } catch (Exception ignored) { }
                            double x = awtX / scaleX;
                            double y = awtY / scaleY;
                            trayPopup.show(trayPopupOwner, x + 22, y - 78);
                            final double popupX = trayPopup.getX();
                            final double popupY = trayPopup.getY();
                            final double popupW = trayPopup.getWidth();
                            final double popupH = trayPopup.getHeight();
                            final double sx = scaleX;
                            final double sy = scaleY;
                            outsideClickWatcher.start((px, py) -> {
                                double logicalX = px / sx;
                                double logicalY = py / sy;
                                return logicalX >= popupX && logicalX <= popupX + popupW
                                        && logicalY >= popupY && logicalY <= popupY + popupH;
                            }, () -> Platform.runLater(() -> {
                                if (trayPopup != null && trayPopup.isShowing()) trayPopup.hide();
                            }));
                        });
                    } else if (e.getButton() == MouseEvent.BUTTON1) {
                        showMainWindow();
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

