package com.bilibili.service.impl;

import com.bilibili.service.BiliService;
import com.bilibili.util.FfmpegUtil;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import okhttp3.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.annotation.PostConstruct;
import javax.annotation.Resource;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;

/**
 * @Description 哔哩哔哩视频下载核心代码
 * @Author Demo
 * @Date 2026-03-18
 */
@Service
public class BiliServiceImpl implements BiliService {

    @Value("${download.path}")
    private String downloadPath;
    @Value("${request.user-agent}")
    private String userAgent;
    @Value("${request.referer}")
    private String referer;
    @Value("${request.cookie.SESSDATA}")
    private String sessData;
    @Value("${request.cookie.bili_jct}")
    private String biliJct;
    @Value("${request.cookie.DedeUserID}")
    private String dedeUserID;

    @Resource
    private OkHttpClient client;
    @Resource(name = "downloadExecutor")
    private ExecutorService executor;

    private final ObjectMapper mapper = new ObjectMapper();

    // 👉 Cookie（核心）
    private String cookie;
    @PostConstruct
    public void init() {
        this.cookie = "SESSDATA=" + sessData
                + "; bili_jct=" + biliJct
                + "; DedeUserID=" + dedeUserID
                + ";";
    }

    @Override
    public void downloadSeries(String bvid) throws Exception {
        JsonNode view = getView(bvid);
        String title = view.get("data").get("title").asText();

        // 👉 视频主目录
        String videoDir = downloadPath + "/" + sanitize(title);
        new File(videoDir).mkdirs();

        JsonNode pages = view.get("data").get("pages");

        List<Future<?>> futures = new ArrayList<>();
        int index = 1;
        for (JsonNode page : pages) {
            long cid = page.get("cid").asLong();
            String part = page.get("part").asText();

            String partName = sanitize(part);
            String mp4Path = videoDir + "/" + partName + ".mp4";
            File mp4 = new File(mp4Path);

            // ✅ 如果已经存在 mp4，直接跳过 & 防止锁坏视频（大于 100 KB）
            if (mp4.exists() && mp4.length() > 1024 * 100) {
                System.out.println("下载完成: " + partName);
                index++;
                continue;
            }

            // ✅ 每个文件一个线程任务
            futures.add(executor.submit(() -> {
                try {
                    downloadSingle(bvid, cid, videoDir, partName);
                } catch (Exception e) {
                    System.err.println("下载失败: " + partName);
                    e.printStackTrace();
                }
            }));

            index++;
        }

        // 等待所有任务完成
        for (Future<?> f : futures) {
            f.get();
        }
        // ✅ 视频集下载完成
        System.out.println("🎉 整个视频集下载完成！");
    }

    //获取视频
    private JsonNode getView(String bvid) throws Exception {
        String url = "https://api.bilibili.com/x/web-interface/view?bvid=" + bvid;

        int retry = 3;

        for (int i = 0; i < retry; i++) {
            try {
                Request req = new Request.Builder()
                        .url(url)
                        .header("User-Agent", userAgent)
                        .header("Referer", referer)
                        .header("Origin", "https://www.bilibili.com")
                        .header("Accept", "application/json, text/plain, */*")
                        .header("Accept-Language", "zh-CN,zh;q=0.9")
                        .header("Connection", "keep-alive")
                        .header("Cookie", cookie)
                        .build();

                Response res = client.newCall(req).execute();

                String body = res.body().string();
                System.out.println("返回内容: " + body);

                if (res.isSuccessful()) {
                    JsonNode json = mapper.readTree(body);

                    if (json.get("code").asInt() == 0) {
                        return json;
                    } else {
                        System.out.println("B站返回错误: " + json.get("message").asText());
                    }
                }

            } catch (Exception e) {
                System.out.println("getView 重试: " + (i + 1));
                Thread.sleep(1000);
            }
        }

        throw new RuntimeException("获取视频信息失败");
    }

    private void downloadSingle(String bvid, long cid, String dir, String name) throws Exception {
        String url = "https://api.bilibili.com/x/player/playurl"
                + "?bvid=" + bvid
                + "&cid=" + cid
                + "&qn=112"
                + "&fnval=16";

        Request req = new Request.Builder()
                .url(url)
                .header("User-Agent", userAgent)
                .header("Referer", referer)
                .header("Origin", "https://www.bilibili.com")
                .header("Accept", "*/*")
                .header("Connection", "keep-alive")
                .header("Cookie", cookie)
                .build();

        Response res = client.newCall(req).execute();
        JsonNode dash = mapper.readTree(res.body().string())
                .get("data").get("dash");

        // 选最高码率视频
        JsonNode bestVideo = null;
        for (JsonNode v : dash.get("video")) {
            if (bestVideo == null || v.get("bandwidth").asInt() > bestVideo.get("bandwidth").asInt()) {
                bestVideo = v;
            }
        }

        String videoUrl = bestVideo.get("baseUrl").asText();
        String audioUrl = dash.get("audio").get(0).get("baseUrl").asText();

        String videoPath = dir + "/" + name + "_video.m4s";
        String audioPath = dir + "/" + name + "_audio.m4s";

        // 👉 下载视频和音频，进度条合并
        downloadVideoAndAudioCombined(videoUrl, audioUrl, videoPath, audioPath, name);

        // 合并
        boolean success = FfmpegUtil.merge(dir, name);

        if (success) {
            // 删除临时 m4s
            deleteTempFiles(dir, name);
        }
    }

    private void downloadVideoAndAudioCombined(String videoUrl, String audioUrl, String videoPath, String audioPath, String name) throws Exception {
        long videoSize = getContentLength(videoUrl);
        long audioSize = getContentLength(audioUrl);
        long totalBytes = videoSize + audioSize;
        long downloaded = 0;

        // 下载视频
        downloaded += downloadWithProgress(videoUrl, videoPath, downloaded, totalBytes, name);

        // 下载音频
        downloaded += downloadWithProgress(audioUrl, audioPath, downloaded, totalBytes, name);

        // 完成后打印 100%
        int barLength = 50;
        StringBuilder bar = new StringBuilder();
        for (int i = 0; i < barLength; i++) bar.append("█");
        System.out.println("\r下载完成: " + name);
    }

    private long downloadWithProgress(String url, String filePath, long downloadedSoFar, long totalBytes, String name) throws Exception {
        Request req = new Request.Builder()
                .url(url)
                .header("User-Agent", userAgent)
                .header("Referer", referer)
                .build();

        Response res = client.newCall(req).execute();
        long contentLength = res.body().contentLength();
        long downloaded = 0;

        try (InputStream in = res.body().byteStream();
             FileOutputStream out = new FileOutputStream(filePath)) {

            byte[] buf = new byte[8192];
            int len;
            int lastProgress = -1;
            while ((len = in.read(buf)) != -1) {
                out.write(buf, 0, len);
                downloaded += len;

                if (totalBytes > 0) {
                    int progress = (int) ((downloaded + downloadedSoFar) * 100 / totalBytes);
                    if (progress != lastProgress) {
                        lastProgress = progress;

                        // 控制台进度条长度 50
                        int barLength = 50;
                        int filledLength = progress * barLength / 100;
                        StringBuilder bar = new StringBuilder();
                        for (int i = 0; i < filledLength; i++) bar.append("█");
                        for (int i = filledLength; i < barLength; i++) bar.append("-");

                        System.out.print("\r[" + bar + "] " + progress + "%  " + name);
                    }
                }
            }
        }

        return downloaded;
    }

    // 获取文件总大小
    private long getContentLength(String url) throws Exception {
        Request req = new Request.Builder()
                .url(url)
                .header("User-Agent", userAgent)
                .header("Referer", referer)
                .build();
        Response res = client.newCall(req).execute();
        return res.body().contentLength();
    }

    //文件名安全处理
    private String sanitize(String name) {
        return name.replaceAll("[\\\\/:*?\"<>|]", "_");
    }

    //删除 m4s 文件
    private void deleteTempFiles(String dir, String name) {
        delete(dir + "/" + name + "_video.m4s");
        delete(dir + "/" + name + "_audio.m4s");
    }
    private void delete(String path) {
        File f = new File(path);
        if (f.exists()) {
            if (!f.delete()) {
                System.out.println("删除失败: " + path);
            }
        }
    }
}
