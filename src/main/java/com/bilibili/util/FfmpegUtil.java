package com.bilibili.util;

/**
 * @Description FFmpeg 视频合成工具
 * @Author Demo
 * @Date 2026-03-18
 */
public class FfmpegUtil {
    public static boolean merge(String dir, String name) throws Exception {

        String video = dir + "/" + name + "_video.m4s";
        String audio = dir + "/" + name + "_audio.m4s";
        String output = dir + "/" + name + ".mp4";

        ProcessBuilder pb = new ProcessBuilder(
                "ffmpeg",
                "-i", video,
                "-i", audio,
                "-c", "copy",
                output
        );

        // FFmpeg 日志输出，建议关闭，如果报错再开启
//        pb.inheritIO();
        Process p = pb.start();
        int code = p.waitFor();
        return code == 0;
    }
}
