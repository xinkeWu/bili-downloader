package com.bilibili.desktop;

import java.io.PrintWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

final class DesktopCrashLog {

    private static final Path LOG = resolveLogPath();

    private DesktopCrashLog() {
    }

    static void install() {
        Thread.setDefaultUncaughtExceptionHandler((thread, error) ->
                write("Uncaught on " + thread.getName(), error));
    }

    static void write(String message, Throwable error) {
        try {
            Files.createDirectories(LOG.getParent());
            try (Writer writer = Files.newBufferedWriter(
                    LOG,
                    StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE,
                    StandardOpenOption.APPEND)) {
                writer.write("\n=== "
                        + LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME)
                        + " ===\n");
                writer.write(message);
                writer.write("\n");
                if (error != null) {
                    error.printStackTrace(new PrintWriter(writer));
                }
            }
        } catch (Exception ignored) {
        }
    }

    static Path logPath() {
        return LOG;
    }

    private static Path resolveLogPath() {
        String localAppData = System.getenv("LOCALAPPDATA");
        if (localAppData != null && !localAppData.isEmpty()) {
            return Paths.get(localAppData, "bili-downloader", "desktop-crash.log");
        }
        return Paths.get(System.getProperty("user.home"), ".bili-downloader", "desktop-crash.log");
    }
}
