package com.bilibili.util;

import java.io.InputStream;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * @Description FFmpeg 视频合成工具
 * @Author Demo
 * @Date 2026-03-18
 */
public class FfmpegUtil {

    private static String resolveFfmpegExecutable() {
        // 1) user override
        String override = System.getProperty("bili.ffmpeg");
        if (override != null) {
            String v = override.trim();
            if (!v.isEmpty()) return v;
        }
        String env = System.getenv("BILI_FFMPEG");
        if (env != null) {
            String v = env.trim();
            if (!v.isEmpty()) return v;
        }

        // 2) bundled with jpackage: place ffmpeg.exe alongside the jar (app/ffmpeg.exe)
        try {
            Path codeSource = Paths.get(FfmpegUtil.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            Path baseDir = Files.isDirectory(codeSource) ? codeSource : codeSource.getParent();
            if (baseDir != null) {
                Path bundled = baseDir.resolve(isWindows() ? "ffmpeg.exe" : "ffmpeg");
                if (Files.exists(bundled)) {
                    return bundled.toAbsolutePath().toString();
                }
            }
        } catch (URISyntaxException ignored) {
            // fall through
        }

        // 3) fallback to PATH
        return "ffmpeg";
    }

    private static boolean isWindows() {
        String os = System.getProperty("os.name");
        return os != null && os.toLowerCase().contains("win");
    }

    public static boolean merge(String dir, String name, String m4sDir) throws Exception {

        Path video = Paths.get(m4sDir, name + "_video.m4s");
        Path audio = Paths.get(m4sDir, name + "_audio.m4s");
        Path output = Paths.get(dir, name + ".mp4");

        ProcessBuilder pb = new ProcessBuilder(
                resolveFfmpegExecutable(),
                "-i", video.toString(),
                "-i", audio.toString(),
                "-c", "copy",
                output.toString()
        );

        // 避免 ffmpeg 输出缓冲区写满导致 waitFor() 假死
        pb.redirectErrorStream(true);
        Process p = pb.start();
        try (InputStream in = p.getInputStream()) {
            byte[] buf = new byte[8192];
            while (in.read(buf) != -1) {
                // discard
            }
        }
        return p.waitFor() == 0;
    }
}
