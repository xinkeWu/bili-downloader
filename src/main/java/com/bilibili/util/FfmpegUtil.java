package com.bilibili.util;

import java.io.InputStream;

/**
 * @Description FFmpeg 视频合成工具
 * @Author Demo
 * @Date 2026-03-18
 */
public class FfmpegUtil {
    public static boolean merge(String dir, String name, String m4sDir) throws Exception {

        String video = m4sDir + "/" + name + "_video.m4s";
        String audio = m4sDir + "/" + name + "_audio.m4s";
        String output = dir + "/" + name + ".mp4";

        ProcessBuilder pb = new ProcessBuilder(
                "ffmpeg",
                "-i", video,
                "-i", audio,
                "-c", "copy",
                output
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
