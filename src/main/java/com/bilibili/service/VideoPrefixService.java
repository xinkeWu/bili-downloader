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

@Service
public class VideoPrefixService {

    private static final Path PREFIX_FILE = resolvePrefixFile();

    @Value("${video.prefix:false}")
    private boolean yamlDefault;

    private volatile boolean currentPrefix;

    @PostConstruct
    public void init() {
        Boolean fromFile = loadFromFile();
        currentPrefix = fromFile != null ? fromFile : yamlDefault;
    }

    public boolean isPrefix() {
        return currentPrefix;
    }

    public synchronized void setPrefix(boolean prefix) {
        currentPrefix = prefix;
        saveToFile(prefix);
    }

    private static Boolean loadFromFile() {
        try {
            if (!Files.exists(PREFIX_FILE)) {
                return null;
            }
            Properties props = new Properties();
            try (InputStreamReader r = new InputStreamReader(Files.newInputStream(PREFIX_FILE), StandardCharsets.UTF_8)) {
                props.load(r);
            }
            String value = props.getProperty("video.prefix");
            if (value == null) {
                return null;
            }
            return Boolean.parseBoolean(value.trim());
        } catch (Exception e) {
            return null;
        }
    }

    private static void saveToFile(boolean prefix) {
        try {
            Path parent = PREFIX_FILE.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Properties props = new Properties();
            props.setProperty("video.prefix", Boolean.toString(prefix));
            try (OutputStreamWriter w = new OutputStreamWriter(Files.newOutputStream(PREFIX_FILE), StandardCharsets.UTF_8)) {
                props.store(w, "bili-downloader video prefix");
            }
        } catch (Exception e) {
            throw new RuntimeException("保存视频前缀设置失败: " + e.getMessage(), e);
        }
    }

    private static Path resolvePrefixFile() {
        String localAppData = System.getenv("LOCALAPPDATA");
        if (localAppData != null && !localAppData.trim().isEmpty()) {
            return Paths.get(localAppData, "bili-downloader", "video-prefix.properties");
        }
        String userHome = System.getProperty("user.home", ".");
        return Paths.get(userHome, ".bili-downloader", "video-prefix.properties");
    }
}
