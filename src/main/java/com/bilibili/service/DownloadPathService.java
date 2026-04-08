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
 * 下载目录：默认来自 application.yml，可被页面修改并持久化到工作目录 download-path.properties。
 */
@Service
public class DownloadPathService {

    private static final Path OVERRIDE_FILE = Paths.get("download-path.properties");

    @Value("${download.path}")
    private String yamlDefault;

    private volatile String currentPath;

    @PostConstruct
    public void init() {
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
        currentPath = n;
        saveToFile(n);
    }

    private static String normalize(String p) {
        return p.replace('\\', '/').replaceAll("/+$", "");
    }

    private String loadFromFile() {
        try {
            if (!Files.exists(OVERRIDE_FILE)) {
                return null;
            }
            Properties props = new Properties();
            try (InputStreamReader r = new InputStreamReader(Files.newInputStream(OVERRIDE_FILE), StandardCharsets.UTF_8)) {
                props.load(r);
            }
            return props.getProperty("download.path");
        } catch (Exception e) {
            return null;
        }
    }

    private void saveToFile(String path) {
        try {
            Properties props = new Properties();
            props.setProperty("download.path", path);
            try (OutputStreamWriter w = new OutputStreamWriter(Files.newOutputStream(OVERRIDE_FILE), StandardCharsets.UTF_8)) {
                props.store(w, "bili-downloader download path override");
            }
        } catch (Exception e) {
            throw new RuntimeException("保存下载目录失败: " + e.getMessage(), e);
        }
    }
}
