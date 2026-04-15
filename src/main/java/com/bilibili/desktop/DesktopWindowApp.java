package com.bilibili.desktop;

import com.bilibili.BiliApplication;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.concurrent.Worker;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonType;
import javafx.scene.layout.BorderPane;
import javafx.scene.web.WebEngine;
import javafx.scene.web.WebView;
import javafx.stage.Stage;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.Environment;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

public class DesktopWindowApp extends Application {

    private ConfigurableApplicationContext spring;

    @Override
    public void start(Stage stage) {
        stage.setTitle("哔哩下载");

        WebView webView = new WebView();
        WebEngine engine = webView.getEngine();
        engine.setJavaScriptEnabled(true);

        BorderPane root = new BorderPane(webView);
        stage.setScene(new Scene(root, 1200, 800));
        stage.show();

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

    private String startSpringAndGetUrl() {
        // Use random port to avoid conflicts
        Map<String, Object> props = new HashMap<>();
        props.put("server.port", "0");
        // browser auto-open is not needed for desktop shell
        props.put("bili.autoOpenBrowser", "false");

        spring = new SpringApplicationBuilder(BiliApplication.class)
                .web(WebApplicationType.SERVLET)
                .headless(false)
                .properties(props)
                .run();

        Environment env = spring.getEnvironment();
        String portStr = env.getProperty("local.server.port");
        int port = portStr == null ? 8080 : Integer.parseInt(portStr);
        String contextPath = env.getProperty("server.servlet.context-path", "");

        String base = "http://127.0.0.1:" + port + (contextPath == null ? "" : contextPath);
        // With server.servlet.context-path=/bili, the UI is served at /bili/ (index.html).
        return base.endsWith("/") ? base : (base + "/");
    }

    private void showStartupErrorAndExit(String title, Throwable err) {
        Alert alert = new Alert(Alert.AlertType.ERROR,
                (err == null ? "" : (err.getClass().getSimpleName() + ": " + err.getMessage())),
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
            if (spring != null) spring.close();
        } finally {
            Platform.exit();
        }
    }
}

