package com.bilibili.service;

import org.springframework.stereotype.Service;

import javax.annotation.PostConstruct;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Properties;

@Service
public class ThemeService {

    private static final Path THEME_FILE = resolveThemeFile();

    private volatile String currentTheme = "dark";

    @PostConstruct
    public void init() {
        String fromFile = loadFromFile();
        if ("light".equals(fromFile) || "dark".equals(fromFile)) {
            currentTheme = fromFile;
        }
    }

    public String getTheme() {
        return currentTheme;
    }

    public synchronized void setTheme(String theme) {
        if (!"light".equals(theme) && !"dark".equals(theme)) {
            throw new IllegalArgumentException("主题只能是 light 或 dark");
        }
        currentTheme = theme;
        saveToFile(theme);
    }

    private static String loadFromFile() {
        try {
            if (!Files.exists(THEME_FILE)) {
                return null;
            }
            Properties props = new Properties();
            try (InputStreamReader r = new InputStreamReader(Files.newInputStream(THEME_FILE), StandardCharsets.UTF_8)) {
                props.load(r);
            }
            return props.getProperty("theme");
        } catch (Exception e) {
            return null;
        }
    }

    private static void saveToFile(String theme) {
        try {
            Path parent = THEME_FILE.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Properties props = new Properties();
            props.setProperty("theme", theme);
            try (OutputStreamWriter w = new OutputStreamWriter(Files.newOutputStream(THEME_FILE), StandardCharsets.UTF_8)) {
                props.store(w, "bili-downloader theme");
            }
        } catch (Exception e) {
            throw new RuntimeException("保存主题失败: " + e.getMessage(), e);
        }
    }

    private static Path resolveThemeFile() {
        String localAppData = System.getenv("LOCALAPPDATA");
        if (localAppData != null && !localAppData.trim().isEmpty()) {
            return Paths.get(localAppData, "bili-downloader", "theme.properties");
        }
        String userHome = System.getProperty("user.home", ".");
        return Paths.get(userHome, ".bili-downloader", "theme.properties");
    }
}
