package com.bilibili.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import java.awt.Desktop;
import java.net.URI;

@Component
public class BrowserAutoOpen implements ApplicationRunner {

    @Value("${bili.autoOpenBrowser:true}")
    private boolean autoOpenBrowser;

    @Value("${server.port:8080}")
    private int port;

    @Value("${server.servlet.context-path:}")
    private String contextPath;

    @Override
    public void run(ApplicationArguments args) {
        if (!autoOpenBrowser) return;
        if (isHeadlessOrUnsupported()) return;

        String base = "http://localhost:" + port + (contextPath == null ? "" : contextPath);
        String url = base.endsWith("/") ? (base + "bili") : (base + "/bili");

        // Give the embedded server a moment to start listening
        new Thread(() -> {
            try {
                Thread.sleep(800);
                Desktop.getDesktop().browse(URI.create(url));
            } catch (Exception ignored) {
            }
        }, "auto-open-browser").start();
    }

    private static boolean isHeadlessOrUnsupported() {
        try {
            return java.awt.GraphicsEnvironment.isHeadless() || !Desktop.isDesktopSupported();
        } catch (Throwable t) {
            return true;
        }
    }
}

