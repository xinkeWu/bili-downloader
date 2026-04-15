package com.bilibili.service.impl;

import com.bilibili.service.BiliService;
import com.bilibili.service.DownloadPathService;
import com.bilibili.util.FfmpegUtil;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.zxing.BarcodeFormat;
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
import java.io.InputStream;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import com.bilibili.web.dto.SeriesParseResult;
import com.bilibili.web.progress.ProgressEvent;
import com.bilibili.web.progress.ProgressHub;

/**
 * @Description 哔哩哔哩视频下载核心代码
 * @Author Demo
 * @Date 2026-03-18
 */
@Service
public class BiliServiceImpl implements BiliService {
    private static final Path COOKIE_PATH = resolveCookiePath();

    @Resource
    private DownloadPathService downloadPathService;
    @Value("${request.user-agent}")
    private String userAgent;
    @Value("${request.referer}")
    private String referer;
    @Value("${video.prefix}")
    private boolean prefix;

    @Resource
    private OkHttpClient client;
    @Resource(name = "downloadExecutor")
    private ExecutorService executor;
    @Resource
    private ProgressHub progressHub;

    private final ObjectMapper mapper = new ObjectMapper();
    // m4s 文件所在目录
    private final static String M4S_PATH = ".download-resource";

    // 👉 Cookie（核心）
    private String cookie;

    public synchronized void updateCookie(String cookie) {
        this.cookie = cookie;
    }
    @PostConstruct
    public void init() throws Exception {
        // cookie.txt 不存在时不自动扫码登录，交给前端“扫码登录”按钮触发
        if (Files.exists(COOKIE_PATH)) {
            this.cookie = getCookie();
        } else {
            this.cookie = "";
        }
    }

    // 获取 cookie
    private synchronized String getCookie() throws Exception {
        // 1️⃣ 内存 cookie 优先
        if (this.cookie == null || this.cookie.isEmpty()) {
            // 2️⃣ 文件 cookie
            String fileCookie = loadCookieFromFile();
            if (fileCookie != null && !fileCookie.isEmpty()) {
                this.cookie = fileCookie;
            }
        }

        if(!checkCookieValid(this.cookie)){
            System.out.println("⚠️ Cookie 已过期");
            // 3️⃣ 扫码登录获取
            loginByQr();
        }
        return this.cookie;
    }

    // 校验 cookie 是否有效
    private boolean checkCookieValid(String cookie) {
        try {
            String url = "https://api.bilibili.com/x/web-interface/nav";

            Request req = new Request.Builder()
                    .url(url)
                    .header("User-Agent", userAgent)
                    .header("Referer", "https://www.bilibili.com")
                    .header("Cookie", cookie)
                    .build();

            try (Response res = client.newCall(req).execute()) {

                if (!res.isSuccessful()) {
                    return false;
                }

                String body = res.body().string();
                JsonNode json = mapper.readTree(body);
                JsonNode data = json.get("data");

                int code = json.get("code").asInt();
                boolean isLogin = data.get("isLogin").asBoolean();

                if (isLogin && code == 0) {
                    return true;
                }
                // -101：未登录 / cookie失效
                return false;
            }
        } catch (Exception e) {
            return false;
        }
    }

    @Override
    public void downloadSeries(String bvid) throws Exception {
        JsonNode view = getView(bvid);
        String title = view.get("data").get("title").asText();

        // 视频主目录
        String base = downloadPathService.getPath();
        String videoDir = base + "/" + sanitize(title);
        String m4sDir = base + "/" + sanitize(title) + "/" + M4S_PATH;
        File dirFile = new File(videoDir);
        // 不存在 → 创建
        if (!dirFile.exists()) {
            boolean ok = dirFile.mkdirs();
            if (!ok) {
                throw new RuntimeException("目录创建失败: " + videoDir);
            }
        }

        JsonNode pages = view.get("data").get("pages");
        List<Future<?>> futures = new ArrayList<>();
        int index = 1;
        for (JsonNode page : pages) {
            long cid = page.get("cid").asLong();
            String part = page.get("part").asText();

            String partName = prefix  ? ("P" + index + "." + sanitize(part)) : sanitize(part);
            String mp4Path = videoDir + "/" + partName + ".mp4";
            File mp4 = new File(mp4Path);

            // ✅ 如果已经存在 mp4，直接跳过 & 防止锁坏视频（大于 100 KB）
            if (mp4.exists() && mp4.length() > 1024 * 100) {
                System.out.println(" ✅ 下载完成: " + partName);
                deleteTempFiles(m4sDir, partName);
                index++;
                continue;
            }

            // ✅ 每个文件一个线程任务
            futures.add(executor.submit(() -> {
                try {
                    // 不带任务ID的下载仍然只输出控制台进度条
                    downloadSingle(null, bvid, cid, videoDir, partName, m4sDir);
                } catch (Exception e) {
                    if (!mp4.exists() && mp4.length() < 1024 * 100) {
                        System.err.println("\r❗ 下载失败: " + partName);
                    }
                    // e.printStackTrace();
                }
            }));
            index++;
        }

        // 等待所有任务完成
        for (Future<?> f : futures) {
            try {
                f.get(5, TimeUnit.MINUTES); // 🔥 防止永久卡死
            } catch (TimeoutException e) {
                // System.out.println("任务超时，强制跳过");
                f.cancel(true);
            }
        }
        //清除残留文件
        boolean ok1 = cleanupResidualFiles(videoDir);
        boolean ok2 = cleanupResourceDirIfComplete(videoDir);
        if(ok1 && ok2){
            System.out.println("🎉 整个视频集下载完成！");
        } else {
            System.out.println("⚠️ 视频下载存在异常，请重试！");
        }
    }

    @Override
    public SeriesParseResult parseSeries(String bvid) throws Exception {
        JsonNode view = getView(bvid);
        String title = view.get("data").get("title").asText();
        JsonNode pages = view.get("data").get("pages");

        List<SeriesParseResult.Page> list = new ArrayList<>();
        int index = 1;
        for (JsonNode page : pages) {
            long cid = page.get("cid").asLong();
            String part = page.get("part").asText();
            list.add(new SeriesParseResult.Page(index, cid, part));
            index++;
        }
        return new SeriesParseResult(bvid, title, list);
    }

    @Override
    public void downloadSelected(String taskId, String bvid, List<Long> cids, boolean resumeMode) throws Exception {
        if (cids == null || cids.isEmpty()) {
            throw new RuntimeException("未选择任何分P");
        }

        Set<Long> cidSet = new HashSet<>(cids);

        JsonNode view = getView(bvid);
        String title = view.get("data").get("title").asText();

        String base = downloadPathService.getPath();
        String videoDir = base + "/" + sanitize(title);
        String m4sDir = base + "/" + sanitize(title) + "/" + M4S_PATH;
        File dirFile = new File(videoDir);
        if (!dirFile.exists()) {
            boolean ok = dirFile.mkdirs();
            if (!ok) {
                throw new RuntimeException("目录创建失败: " + videoDir);
            }
        }

        JsonNode pages = view.get("data").get("pages");
        List<Future<?>> futures = new ArrayList<>();
        List<Long> selectedCidList = new ArrayList<>();
        int index = 1;
        for (JsonNode page : pages) {
            long cid = page.get("cid").asLong();
            String part = page.get("part").asText();

            boolean selected = cidSet.contains(cid);
            String partName = prefix ? ("P" + index + "." + sanitize(part)) : sanitize(part);
            index++;

            if (!selected) {
                continue;
            }
            selectedCidList.add(cid);
            if (Thread.currentThread().isInterrupted()) {
                throw new InterruptedException("下载已暂停");
            }

            if (taskId != null && !resumeMode) {
                progressHub.publish(new ProgressEvent(taskId, cid, 0, "downloading", null));
            }

            String mp4Path = videoDir + "/" + partName + ".mp4";
            File mp4 = new File(mp4Path);
            if (mp4.exists() && mp4.length() > 1024 * 100) {
                System.out.println(" ✅ 下载完成: " + partName);
                deleteTempFiles(m4sDir, partName);
                if (taskId != null) {
                    progressHub.publish(new ProgressEvent(taskId, cid, 100, "done", "已存在，跳过"));
                }
                continue;
            }

            futures.add(executor.submit(() -> {
                try {
                    if (Thread.currentThread().isInterrupted()) {
                        throw new InterruptedException("下载已暂停");
                    }
                    downloadSingle(taskId, bvid, cid, videoDir, partName, m4sDir);
                    if (taskId != null) {
                        progressHub.publish(new ProgressEvent(taskId, cid, 100, "done", null));
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    if (taskId != null) {
                        progressHub.publish(new ProgressEvent(taskId, cid, 0, "paused", "已暂停"));
                    }
                } catch (Exception e) {
                    if (!mp4.exists() && mp4.length() < 1024 * 100) {
                        System.err.println("\r❗ 下载失败: " + partName);
                    }
                    if (taskId != null) {
                        progressHub.publish(new ProgressEvent(taskId, cid, 0, "error", e.getMessage()));
                    }
                }
            }));
        }

        for (Future<?> f : futures) {
            try {
                f.get(5, TimeUnit.MINUTES);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                for (Future<?> running : futures) {
                    running.cancel(true);
                }
                if (taskId != null) {
                    for (Long cid : selectedCidList) {
                        progressHub.publish(new ProgressEvent(taskId, cid, 0, "paused", "已暂停"));
                    }
                }
                throw new RuntimeException("下载已暂停");
            } catch (TimeoutException e) {
                f.cancel(true);
            }
        }

        boolean ok1 = cleanupResidualFiles(videoDir);
        boolean ok2 = cleanupResourceDirIfComplete(videoDir);
        if (ok1 && ok2) {
            System.out.println("🎉 勾选分P下载完成！");
        } else {
            System.out.println("⚠️ 勾选分P下载存在异常，请重试！");
        }
    }

    // 获取视频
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

                try (Response res = client.newCall(req).execute()){
                    String body = res.body().string();
                    System.out.println("返回内容: " + body);

                    if (res.isSuccessful()) {
                        JsonNode json = mapper.readTree(body);

                        int code = json.get("code").asInt();
                        if (code == 0) {
                            return json;
                        } else if (code == -101 || code == -400){
                            System.out.println("⚠️ Cookie可能失效，重新登录...");
                            // 自动刷新
                            loginByQr();
                            return getView(bvid); // 重试一次
                        } else {
                            throw new RuntimeException("接口异常: " + code);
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

    private void downloadSingle(String taskId, String bvid, long cid, String dir, String name, String m4sDir) throws Exception {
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
            // 👉 一次遍历选最优（按 id + bandwidth）
            for (JsonNode v : dash.get("video")) {

                if (bestVideo == null) {
                    bestVideo = v;
                    continue;
                }

                int id1 = v.get("id").asInt();
                int id2 = bestVideo.get("id").asInt();

                if (id1 > id2 ||
                        (id1 == id2 && v.get("bandwidth").asInt() > bestVideo.get("bandwidth").asInt())) {
                    bestVideo = v;
                }
            }

            if (bestVideo == null) {
                throw new RuntimeException("未找到可用视频流");
            }

            // 👉 判断是否低于1080P（关键）
            int bestId = bestVideo.get("id").asInt();

            String qualityMsg = "";
            if (bestId < 80) { // 80 = 1080P
                qualityMsg = " ⚠️ 当前视频最高仅支持 "
                        + bestVideo.get("height").asInt() + "P，已自动选择最高清晰度";
            }

            String videoUrl = bestVideo.get("baseUrl").asText();
            String audioUrl = dash.get("audio").get(0).get("baseUrl").asText();

            String videoPath = m4sDir + "/" + name + "_video.m4s";
            String audioPath = m4sDir + "/" + name + "_audio.m4s";

            // 👉 下载视频和音频，进度条合并
            downloadVideoAndAudioCombined(taskId, cid, videoUrl, audioUrl, videoPath, audioPath, name, qualityMsg);

            // 合并
            if (taskId != null) {
                progressHub.publish(new ProgressEvent(taskId, cid, 99, "merging", null));
            }
            FfmpegUtil.merge(dir, name , m4sDir);
        }
    }

    private void downloadVideoAndAudioCombined(String taskId,
                                               long cid,
                                               String videoUrl,
                                               String audioUrl,
                                               String videoPath,
                                               String audioPath,
                                               String name,
                                               String qualityMsg) throws Exception {

        long videoSize = getContentLength(videoUrl);
        long audioSize = getContentLength(audioUrl);

        long totalBytes = videoSize + audioSize;

        long downloaded = 0;

        // 视频
        downloaded += downloadWithProgress(taskId, cid, videoUrl, videoPath, downloaded, totalBytes, name);

        // 音频
        downloaded += downloadWithProgress(taskId, cid, audioUrl, audioPath, downloaded, totalBytes, name);

        // 👉 重命名 tmp → 正式文件
        renameTmp(videoPath);
        renameTmp(audioPath);

        System.out.println("\r ✅ 下载完成: " + name + "  " + qualityMsg);
    }
    // tmp 文件处理
    private void renameTmp(String filePath) {
        Path tmp = Paths.get(filePath + ".tmp");
        Path target = Paths.get(filePath);
        try {
            if (!Files.exists(tmp)) {
                return;
            }
            // ✅ 如果目标存在，先删除
            if (Files.exists(target)) {
                Files.delete(target);
            }
            // ✅ 原子替换
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
        } catch (Exception e) {
            // e.printStackTrace();
        }
    }

    // 下载
    private long downloadWithProgress(String taskId,
                                      long cid,
                                      String url,
                                      String filePath,
                                      long downloadedSoFar,
                                      long totalBytes,
                                      String name) throws Exception {

        File tmpFile = new File(filePath + ".tmp");
        // ✅ 确保父目录存在
        File parent = tmpFile.getParentFile();
        if (!parent.exists()) {
            parent.mkdirs();
        }
        // 👉 断点续传
        long downloaded = tmpFile.exists() ? tmpFile.length() : 0;
        int maxRetry = 5;

        for (int retry = 0; retry < maxRetry; retry++) {
            if (Thread.currentThread().isInterrupted()) {
                throw new InterruptedException("下载已暂停");
            }
            long startTime = System.currentTimeMillis(); // ✅ 整体超时控制
            try {
                Request req = new Request.Builder()
                        .url(url)
                        .header("User-Agent", userAgent)
                        .header("Referer", referer)
                        .header("Range", "bytes=" + downloaded + "-")
                        .header("Accept-Encoding", "identity")
                        .build();
                try (Response res = client.newCall(req).execute()) {
                    if (!res.isSuccessful()) {
                        throw new RuntimeException("请求失败: " + res.code());
                    }
                    InputStream in = res.body().byteStream();
                    try (FileOutputStream out = new FileOutputStream(tmpFile, true)) {

                        byte[] buf = new byte[8192];
                        int len;
                        int lastProgress = -1;

                        long lastTime = System.currentTimeMillis(); // ✅ 数据更新时间

                        while (true) {
                            if (Thread.currentThread().isInterrupted()) {
                                throw new InterruptedException("下载已暂停");
                            }
                            // ✅ 1. 读数据（可能阻塞，但会被 readTimeout 打断）
                            len = in.read(buf);
                            // ✅ 2. 结束
                            if (len == -1) {
                                break;
                            }
                            out.write(buf, 0, len);
                            downloaded += len;
                            // ✅ 3. 更新“有数据时间”
                            lastTime = System.currentTimeMillis();
                            // ✅ 4. 卡死检测（双保险）
                            if (System.currentTimeMillis() - lastTime > 60000) {
                                throw new RuntimeException("下载卡死（60秒无数据）: " + name);
                            }
                            // ✅ 5. 整体超时（防止慢速假死）
                            if (System.currentTimeMillis() - startTime > 5 * 60 * 1000) {
                                throw new RuntimeException("下载超时（5分钟）: " + name);
                            }
                            // ✅ 6. 进度条
                            if (totalBytes > 0) {
                                int progress = (int) ((downloaded + downloadedSoFar) * 100 / totalBytes);

                                if (progress != lastProgress) {
                                    lastProgress = progress;
                                    if (taskId != null) {
                                        progressHub.publish(new ProgressEvent(taskId, cid, progress, "downloading", null));
                                    }

                                    int barLength = 50;
                                    int filledLength = progress * barLength / 100;

                                    StringBuilder bar = new StringBuilder();
                                    for (int i = 0; i <= filledLength; i++) bar.append("█");
                                    for (int i = filledLength; i < barLength; i++) bar.append("-");

                                    System.out.print("\r[" + bar + "] " + progress + "%  " + name);
                                }
                            }
                        }
                    }
                }
                // ✅ 成功直接 break
                break;
            } catch (InterruptedException e) {
                throw e;
            } catch (Exception e) {
                System.out.println("\r⚠️ 下载失败，重试 " + (retry + 1) + "/" + maxRetry + " : " + name);
                if (retry == maxRetry - 1) {
                    throw e;
                }
                // ✅ 关键：重新计算已下载大小（防止写入失败）
                downloaded = tmpFile.exists() ? tmpFile.length() : 0;
                // ✅ 指数退避
                Thread.sleep(1000 * (retry + 1));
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
                .header("Accept-Encoding", "identity")
                .build();
        try (Response res = client.newCall(req).execute()) {
            long len = res.body().contentLength();
            return len > 0 ? len : 0;
        }
    }

    // 文件名安全处理
    private String sanitize(String name) {
        // 去非法字符
        name = name.replaceAll("[\\\\/:*?\"<>|]", "_");
        // 去尾部点和空格（Windows坑）
        name = name.replaceAll("[\\.\\s]+$", "");
        // 限制长度（关键）
        if (name.length() > 100) {
            name = name.substring(0, 100);
        }
        return name;
    }

    // 删除 m4s 文件
    private void deleteTempFiles(String dir, String name) {
        delete(dir + "/" + name + "_video.m4s");
        delete(dir + "/" + name + "_audio.m4s");
    }
    private void delete(String path) {
        File f = new File(path);
        if (!f.exists()) {
            return;
        }
        long timeoutMs = 3000; // 👉 最多删 3 秒
        long start = System.currentTimeMillis();
        while (System.currentTimeMillis() - start < timeoutMs) {
            if (!f.exists()) {
                return; // 已被删除
            }
            if (f.delete()) {
                // System.out.println("🧹 已删除: " + path);
                return;
            }
            try {
                Thread.sleep(200); // 小间隔重试
            } catch (InterruptedException ignored) {}
        }
        // ⏰ 超时放弃
    }

    // 登录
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

    // 获取二维码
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

    // 生成二维码图片
    public void saveQrImage(String qrText, String filePath) throws Exception {
        int width = 300;  // 图片宽度
        int height = 300; // 图片高度

        QRCodeWriter qrCodeWriter = new QRCodeWriter();
        BitMatrix bitMatrix = qrCodeWriter.encode(qrText, BarcodeFormat.QR_CODE, width, height);

        Path path = FileSystems.getDefault().getPath(filePath);
        MatrixToImageWriter.writeToPath(bitMatrix, "PNG", path);

        System.out.println("二维码已生成到: " + filePath);
    }

    // 轮询登录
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

    // 保存 cookie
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

    // 保存 cookie
    private void saveCookieToFile(String cookie) throws Exception {
        Path path = COOKIE_PATH;
        Path parent = path.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Files.write(path, cookie.getBytes());
        System.out.println("✅ Cookie 已保存到: " + path.toAbsolutePath());
    }

    // 读取 cookie
     public String loadCookieFromFile() {
        try {
            if (!Files.exists(COOKIE_PATH)) {
                return null;
            }
            return new String(Files.readAllBytes(COOKIE_PATH));
        } catch (Exception e) {
            return null;
        }
    }

    private static Path resolveCookiePath() {
        String localAppData = System.getenv("LOCALAPPDATA");
        if (localAppData != null && !localAppData.trim().isEmpty()) {
            return Paths.get(localAppData, "bili-downloader", "cookie.txt");
        }
        String userHome = System.getProperty("user.home", ".");
        return Paths.get(userHome, ".bili-downloader", "cookie.txt");
    }

    // 清除 m4s 临时文件
    private boolean cleanupResidualFiles(String dir) {
        File resourceDir = new File(dir,M4S_PATH);
        if (!resourceDir.exists() || !resourceDir.isDirectory()) {
            return true; // 没有资源目录，视为干净
        }

        File[] files = resourceDir.listFiles();
        if (files == null) return true;

        boolean allClean = true;
        for (File f : files) {
            String name = f.getName();
            // 👉 只处理 m4s / tmp
            if (!(name.endsWith(".m4s") || name.endsWith(".tmp"))) {
                continue;
            }
            // 👉 提取 baseName
            String baseName = name
                    .replace("_video.m4s", "")
                    .replace("_audio.m4s", "")
                    .replace("_video.m4s.tmp", "")
                    .replace("_audio.m4s.tmp", "");
            File mp4 = new File(dir, baseName + ".mp4");
            // ✅ 只有 mp4 正常才删除
            if (mp4.exists() && mp4.length() > 1024 * 100) {
                if (!deleteWithTimeout(f, 3000)) {
                    // System.out.println("⚠️ 删除超时(跳过): " + f.getName());
                    allClean = false;
                }
            } else {
                // 👉 不删除未完成任务
                allClean = false;
            }
        }
        return allClean;
    }
    private boolean deleteWithTimeout(File file, long timeoutMs) {
        long start = System.currentTimeMillis();
        while (System.currentTimeMillis() - start < timeoutMs) {
            if (!file.exists() || file.delete()) {
                return true;
            }
            try {
                Thread.sleep(200);
            } catch (InterruptedException ignored) {}
        }
        return false;
    }

    // 删除临时目录
    private boolean cleanupResourceDirIfComplete(String dir) {
        File resourceDir = new File(dir,M4S_PATH);
        // ✅ 没有目录，直接算成功
        if (!resourceDir.exists() || !resourceDir.isDirectory()) {
            return true;
        }
        File[] files = resourceDir.listFiles();
        if (files == null || files.length == 0) {
            return resourceDir.delete(); // 空目录直接删
        }
        // ❗ 是否允许删除整个目录
        boolean safeToDeleteDir = true;
        for (File f : files) {
            String name = f.getName();
            // ❗ 只要有 tmp，说明还有未完成下载
            if (name.endsWith(".tmp")) {
                // System.out.println("⏭ 存在未完成下载，跳过目录删除");
                return false;
            }
            // 👉 提取 baseName
            String baseName = name
                    .replace("_video.m4s", "")
                    .replace("_audio.m4s", "")
                    .replace("_video.m4s.tmp", "")
                    .replace("_audio.m4s.tmp", "");
            File mp4 = new File(dir, baseName + ".mp4");
            // ❗ 只要有一个 mp4 不存在或异常，就不能删目录
            if (!mp4.exists() || mp4.length() <= 1024 * 100) {
                safeToDeleteDir = false;
                break;
            }
        }
        // ✅ 条件全部满足 → 删除整个目录
        if (safeToDeleteDir) {
            boolean deleted = deleteDirWithRetry(resourceDir, 3000);
            if (!deleted) {
                // System.out.println("⚠️ 临时目录删除失败（可能被占用），请检查自行删除");
            }
            return deleted;
        }
        return false;
    }
    private boolean deleteDirWithRetry(File dir, long timeoutMs) {
        long start = System.currentTimeMillis();
        while (System.currentTimeMillis() - start < timeoutMs) {
            if (!dir.exists()) {
                return true;
            }
            deleteDir(dir);
            if (!dir.exists()) {
                return true;
            }
            try {
                Thread.sleep(200);
            } catch (InterruptedException ignored) {}
        }
        return false;
    }
    private void deleteDir(File dir) {
        File[] files = dir.listFiles();
        if (files != null) {
            for (File f : files) {
                if (f.isDirectory()) {
                    deleteDir(f);
                } else {
                    f.delete();
                }
            }
        }
        dir.delete();
    }
}
