package com.bilibili.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.annotation.PostConstruct;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Properties;

/**
 * 下载目录：默认来自 application.yml，可被页面修改并持久化到用户目录 download-path.properties。
 */
@Service
public class DownloadPathService {

    private static final Path LEGACY_OVERRIDE_FILE = Paths.get("download-path.properties");
    private static final Path OVERRIDE_FILE = resolveOverrideFile();

    @Value("${download.path}")
    private String yamlDefault;

    private volatile String currentPath;

    @PostConstruct
    public void init() {
        // 启动时优先读取用户覆盖配置；没有覆盖时回退到 application.yml 默认值。
        String fromFile = loadFromFile();
        if (fromFile != null && !fromFile.isEmpty()) {
            currentPath = normalize(fromFile);
        } else {
            currentPath = normalize(yamlDefault);
        }
    }

    public String getPath() {
        return currentPath;
    }

    public synchronized void setPath(String path) {
        if (path == null || path.trim().isEmpty()) {
            throw new IllegalArgumentException("下载目录不能为空");
        }
        String n = normalize(path.trim());
        if (n.isEmpty()) {
            throw new IllegalArgumentException("下载目录不能为空");
        }
        // 内存状态与磁盘配置同步更新，保证重启后仍生效。
        currentPath = n;
        saveToFile(n);
    }

    private static String normalize(String p) {
        return p.replace('\\', '/').replaceAll("/+$", "");
    }

    private String loadFromFile() {
        try {
            // 兼容旧版相对路径文件，优先读取用户目录下的新配置位置。
            Path source = Files.exists(OVERRIDE_FILE) ? OVERRIDE_FILE : (Files.exists(LEGACY_OVERRIDE_FILE) ? LEGACY_OVERRIDE_FILE : null);
            if (source == null) {
                return null;
            }
            Properties props = new Properties();
            try (InputStreamReader r = new InputStreamReader(Files.newInputStream(source), StandardCharsets.UTF_8)) {
                props.load(r);
            }
            return props.getProperty("download.path");
        } catch (Exception e) {
            return null;
        }
    }

    private void saveToFile(String path) {
        try {
            Path parent = OVERRIDE_FILE.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Properties props = new Properties();
            props.setProperty("download.path", path);
            try (OutputStreamWriter w = new OutputStreamWriter(Files.newOutputStream(OVERRIDE_FILE), StandardCharsets.UTF_8)) {
                props.store(w, "bili-downloader download path override");
            }
        } catch (Exception e) {
            throw new RuntimeException("保存下载目录失败: " + e.getMessage(), e);
        }
    }

    private static Path resolveOverrideFile() {
        // Windows 优先 LOCALAPPDATA；其他环境回退到用户目录下隐藏文件夹。
        String localAppData = System.getenv("LOCALAPPDATA");
        if (localAppData != null && !localAppData.trim().isEmpty()) {
            return Paths.get(localAppData, "bili-downloader", "download-path.properties");
        }
        String userHome = System.getProperty("user.home", ".");
        return Paths.get(userHome, ".bili-downloader", "download-path.properties");
    }
}
