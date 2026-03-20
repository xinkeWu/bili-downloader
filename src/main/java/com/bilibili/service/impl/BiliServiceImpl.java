package com.bilibili.service.impl;

import com.bilibili.service.BiliService;
import com.bilibili.util.FfmpegUtil;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.MultiFormatWriter;
import com.google.zxing.client.j2se.MatrixToImageWriter;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import okhttp3.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.annotation.PostConstruct;
import javax.annotation.Resource;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FileWriter;
import java.io.InputStream;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;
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

    @Resource
    private OkHttpClient client;
    @Resource(name = "downloadExecutor")
    private ExecutorService executor;

    private final ObjectMapper mapper = new ObjectMapper();
    private final Scanner scanner = new Scanner(System.in);

    // 👉 Cookie（核心）
    private String cookie;
    @PostConstruct
    public void init() throws Exception {
        if (!Files.exists(Paths.get("cookie.txt"))) {
            System.out.println("未检测到Cookie，开始扫码登录...");
            loginByQr();
        }
        Path path = Paths.get("cookie.txt");
        this.cookie = new String(Files.readAllBytes(path));
    }

    //校验cookie是否过期
    private synchronized String getCookie() throws Exception {
        // 1️⃣ 内存 cookie 优先
        if (this.cookie != null && !this.cookie.isEmpty()) return this.cookie;

        // 2️⃣ 文件 cookie
        String fileCookie = loadCookieFromFile();
        if (fileCookie != null && !fileCookie.isEmpty()) {
            this.cookie = fileCookie;
            return this.cookie;
        }

        // 3️⃣ 扫码登录获取
        loginByQr();
        return this.cookie;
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

//            String partName = "P" + index + "."+ sanitize(part);
            String partName = sanitize(part);
            String mp4Path = videoDir + "/" + partName + ".mp4";
            File mp4 = new File(mp4Path);

            // ✅ 如果已经存在 mp4，直接跳过 & 防止锁坏视频（大于 100 KB）
            if (mp4.exists() && mp4.length() > 1024 * 100) {
                System.out.println(" ✅ 下载完成: " + partName);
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
        String cookie = getCookie(); // ✅ 确保 cookie 有效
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

                try (Response res = client.newCall(req).execute()){
                    String body = res.body().string();
                    System.out.println("返回内容: " + body);

                    if (res.isSuccessful()) {
                        JsonNode json = mapper.readTree(body);

                        if (json.get("code").asInt() == 0) {
                            return json;
                        } else {
                            System.out.println("⚠️ Cookie可能失效，重新登录...");
                            // 自动刷新
                            loginByQr();
                            cookie = this.cookie;
                            return getView(bvid); // 重试一次
                        }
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
        String cookie = getCookie(); // ✅ 确保 cookie 有效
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

        try (Response res = client.newCall(req).execute()){
            JsonNode dash = mapper.readTree(res.body().string())
                    .get("data").get("dash");
            // 选最高码率视频
            JsonNode bestVideo = null;
            // ✅ 第一轮：优先找 1080P
            for (JsonNode v : dash.get("video")) {
                int height = v.get("height").asInt();
                if (height >= 1080) {
                    if (bestVideo == null ||
                            v.get("bandwidth").asInt() > bestVideo.get("bandwidth").asInt()) {
                        bestVideo = v;
                    }
                }
            }
            // ✅ 第二轮：如果没有1080P，降级
            if (bestVideo == null) {
                //是否重新刷新cookie
                System.out.println("⚠️ 当前视频没有1080P，是否重新登录尝试: 1 是，2 否");
                String content = scanner.nextLine();
                if("1".equals(content)){
                    loginByQr(); // 自动扫码登录
                    cookie = this.cookie;
                    downloadSingle(bvid, cid, dir, name); // 重试一次
                }

                System.out.println("已为您自动降级为最高清晰度");
                for (JsonNode v : dash.get("video")) {
                    if (bestVideo == null ||
                            v.get("bandwidth").asInt() > bestVideo.get("bandwidth").asInt()) {
                        bestVideo = v;
                    }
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
        System.out.println("\r ✅ 下载完成: " + name);
    }

    private long downloadWithProgress(String url, String filePath, long downloadedSoFar, long totalBytes, String name) throws Exception {
        Request req = new Request.Builder()
                .url(url)
                .header("User-Agent", userAgent)
                .header("Referer", referer)
                .build();

        try (Response res = client.newCall(req).execute()){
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
    }

    // 获取文件总大小
    private long getContentLength(String url) throws Exception {
        Request req = new Request.Builder()
                .url(url)
                .header("User-Agent", userAgent)
                .header("Referer", referer)
                .build();
        try (Response res = client.newCall(req).execute()){
            return res.body().contentLength();
        }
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

    //登录
    public void loginByQr() throws Exception {
        while (true) {
            // 1. 获取二维码
            Map<String, String> qr = getQrCode();
            String qrUrl = qr.get("qrUrl");
            String key = qr.get("key");

            // 2. 生成二维码图片
            System.out.println("\n📱 请使用B站APP扫码登录：\n");
            saveQrImage(qrUrl,"qrcode.png");

            // 3. 轮询登录
            String cookie = pollLoginWithStatus(key);

            if (cookie != null) {
                saveCookieToFile(cookie);
                // ✅ 必须更新内存 cookie（否则后续请求还是旧cookie）
                this.cookie = cookie;
                System.out.println("🎉 登录成功！");
                return;
            }

            System.out.println("🔄 二维码已过期，重新生成...\n");
        }
    }

    //获取二维码
    public Map<String, String> getQrCode() throws Exception {

        String url = "https://passport.bilibili.com/x/passport-login/web/qrcode/generate";

        Request req = new Request.Builder()
                .url(url)
                .get()
                .build();

        try (Response res = client.newCall(req).execute()) {
            String body = res.body().string();

            JsonNode json = mapper.readTree(body).get("data");

            String qrUrl = json.get("url").asText();
            String key = json.get("qrcode_key").asText();

            Map<String, String> map = new HashMap<>();
            map.put("qrUrl", qrUrl);
            map.put("key", key);

            return map;
        }
    }

    //生成二维码图片
    public void saveQrImage(String qrText, String filePath) throws Exception {
        int width = 300;  // 图片宽度
        int height = 300; // 图片高度

        QRCodeWriter qrCodeWriter = new QRCodeWriter();
        BitMatrix bitMatrix = qrCodeWriter.encode(qrText, BarcodeFormat.QR_CODE, width, height);

        Path path = FileSystems.getDefault().getPath(filePath);
        MatrixToImageWriter.writeToPath(bitMatrix, "PNG", path);

        System.out.println("二维码已生成到: " + filePath);
    }

    //轮询登录
    public String pollLoginWithStatus(String key) throws Exception {

        String url = "https://passport.bilibili.com/x/passport-login/web/qrcode/poll?qrcode_key=" + key;

        int lastStatus = -1;

        for (int i = 0; i < 120; i++) {

            Request req = new Request.Builder().url(url).get().build();

            try (Response res = client.newCall(req).execute()) {

                JsonNode data = mapper.readTree(res.body().string()).get("data");
                int code = data.get("code").asInt();

                // ✅ 状态变化才打印（避免刷屏）
                if (code != lastStatus) {
                    lastStatus = code;

                    switch (code) {
                        case 86101:
                            System.out.println("⏳ 等待扫码...");
                            break;
                        case 86090:
                            System.out.println("📲 已扫码，请在手机确认...");
                            break;
                        case 0:
                            System.out.println("✅ 登录成功，获取Cookie中...");
                            return extractCookie(res);
                        case 86038:
                            return null; // 二维码过期
                        default:
                            System.out.println("未知状态: " + code);
                    }
                }
            }

            Thread.sleep(1000);
        }

        return null;
    }

    //保存cookie
    private String extractCookie(Response res) {

        List<String> cookies = res.headers("Set-Cookie");

        StringBuilder sb = new StringBuilder();

        for (String c : cookies) {
            sb.append(c.split(";")[0]).append("; ");
        }

        String cookie = sb.toString();

        // 🔥 只保留关键字段（更干净）
        return filterCookie(cookie);
    }
    private String filterCookie(String cookie) {

        Map<String, String> map = new HashMap<>();

        for (String item : cookie.split(";")) {
            String[] kv = item.trim().split("=");

            if (kv.length == 2) {
                map.put(kv[0], kv[1]);
            }
        }

        return "SESSDATA=" + map.get("SESSDATA")
                + "; bili_jct=" + map.get("bili_jct")
                + "; DedeUserID=" + map.get("DedeUserID");
    }

    //保存cookie
    private void saveCookieToFile(String cookie) throws Exception {
        Path path = Paths.get("cookie.txt");
        Files.write(path, cookie.getBytes());
        System.out.println("✅ Cookie 已保存到: " + path.toAbsolutePath());
    }

    //读取cookie
     public String loadCookieFromFile() {
        try {
            return new String(Files.readAllBytes(Paths.get("cookie.txt")));
        } catch (Exception e) {
            return null;
        }
    }

}
