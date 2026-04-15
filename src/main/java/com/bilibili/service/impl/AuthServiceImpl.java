package com.bilibili.service.impl;

import com.bilibili.service.AuthService;
import com.bilibili.web.dto.QrLoginPollResponse;
import com.bilibili.web.dto.QrLoginStartResponse;
import com.bilibili.web.dto.UserInfo;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.client.j2se.MatrixToImageWriter;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.io.ByteArrayOutputStream;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
public class AuthServiceImpl implements AuthService {

    @Value("${request.user-agent}")
    private String userAgent;

    @Resource
    private OkHttpClient client;

    @Resource
    private BiliServiceImpl biliServiceImpl;

    private final ObjectMapper mapper = new ObjectMapper();
    private static final Path COOKIE_PATH = resolveCookiePath();

    @Override
    public UserInfo me() {
        try {
            String cookie = loadCookieFromFile();
            if (cookie == null || cookie.trim().isEmpty()) {
                return new UserInfo(false, null, null);
            }
            return nav(cookie);
        } catch (Exception e) {
            return new UserInfo(false, null, null);
        }
    }

    @Override
    public QrLoginStartResponse startQrLogin() throws Exception {
        Map<String, String> qr = getQrCode();
        String qrUrl = qr.get("qrUrl");
        String key = qr.get("key");

        String dataUrl = "data:image/png;base64," + toPngBase64(qrUrl);
        return new QrLoginStartResponse(key, dataUrl);
    }

    @Override
    public QrLoginPollResponse pollQrLogin(String key) throws Exception {
        try {
            String url = "https://passport.bilibili.com/x/passport-login/web/qrcode/poll?qrcode_key=" + key;
            Request req = new Request.Builder()
                    .url(url)
                    .header("User-Agent", userAgent)
                    .header("Referer", "https://www.bilibili.com")
                    .get()
                    .build();

            try (Response res = client.newCall(req).execute()) {
                ResponseBody responseBody = res.body();
                if (responseBody == null) {
                    return new QrLoginPollResponse(-1, "轮询登录状态失败：响应为空", false, null);
                }
                String body = responseBody.string();
                JsonNode root = mapper.readTree(body);
                JsonNode data = root.path("data");
                int code = data.path("code").asInt(-1);
                String message = data.has("message") ? data.get("message").asText() : null;

                if (code == 0) {
                    String cookie = extractCookie(res);
                    if (!isValidCookie(cookie)) {
                        cookie = parseCookieFromLoginUrl(data.path("url").asText(""));
                    }
                    if (!isValidCookie(cookie)) {
                        return new QrLoginPollResponse(code, "登录回调成功，但未提取到有效Cookie，请重试", false, null);
                    }
                    saveCookieToFile(cookie);
                    biliServiceImpl.updateCookie(cookie);

                    // Cookie 已保存即视为登录成功；用户信息查询失败不影响前端收敛状态。
                    UserInfo user;
                    try {
                        user = nav(cookie);
                        if (user == null || !user.isLogin()) {
                            user = new UserInfo(true, null, null);
                        }
                    } catch (Exception e) {
                        user = new UserInfo(true, null, null);
                    }
                    return new QrLoginPollResponse(code, "登录成功", true, user);
                }

                String msg;
                if (code == 86101) msg = "等待扫码";
                else if (code == 86090) msg = "已扫码，请在手机确认";
                else if (code == 86038) msg = "二维码已过期";
                else msg = (message == null || message.isEmpty()) ? ("状态码: " + code) : message;

                return new QrLoginPollResponse(code, msg, false, null);
            }
        } catch (Exception e) {
            String msg = e.getMessage() == null ? "轮询异常，请重试" : ("轮询异常: " + e.getMessage());
            return new QrLoginPollResponse(-1, msg, false, null);
        }
    }

    @Override
    public void logout() {
        try {
            Files.deleteIfExists(COOKIE_PATH);
        } catch (Exception ignored) {}
        biliServiceImpl.updateCookie("");
    }

    private Map<String, String> getQrCode() throws Exception {
        String url = "https://passport.bilibili.com/x/passport-login/web/qrcode/generate";
        Request req = new Request.Builder()
                .url(url)
                .header("User-Agent", userAgent)
                .header("Referer", "https://www.bilibili.com")
                .header("Accept", "application/json, text/plain, */*")
                .get()
                .build();
        try (Response res = client.newCall(req).execute()) {
            ResponseBody responseBody = res.body();
            if (responseBody == null) {
                throw new IllegalStateException("二维码接口返回为空");
            }
            String body = responseBody.string();
            JsonNode root = mapper.readTree(body);
            if (root == null) {
                throw new IllegalStateException("二维码接口返回为空");
            }
            if (!res.isSuccessful()) {
                throw new IllegalStateException("二维码接口请求失败: HTTP " + res.code());
            }
            int code = root.path("code").asInt(-1);
            if (code != 0) {
                String msg = root.path("message").asText();
                if (msg == null || msg.isEmpty()) {
                    msg = "二维码接口返回异常(code=" + code + ")";
                }
                throw new IllegalStateException(msg);
            }
            JsonNode data = root.path("data");
            String qrUrl = data.path("url").asText();
            String key = data.path("qrcode_key").asText();
            if (qrUrl == null || qrUrl.isEmpty() || key == null || key.isEmpty()) {
                throw new IllegalStateException("二维码数据不完整，请稍后重试");
            }

            Map<String, String> map = new HashMap<>();
            map.put("qrUrl", qrUrl);
            map.put("key", key);
            return map;
        }
    }

    private String toPngBase64(String qrText) throws Exception {
        int width = 300;
        int height = 300;
        QRCodeWriter writer = new QRCodeWriter();
        BitMatrix bitMatrix = writer.encode(qrText, BarcodeFormat.QR_CODE, width, height);
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            MatrixToImageWriter.writeToStream(bitMatrix, "PNG", out);
            return Base64.getEncoder().encodeToString(out.toByteArray());
        }
    }

    private String extractCookie(Response res) {
        List<String> cookies = res.headers("Set-Cookie");
        if (cookies == null || cookies.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        for (String c : cookies) {
            sb.append(c.split(";")[0]).append("; ");
        }
        return filterCookie(sb.toString());
    }

    private String parseCookieFromLoginUrl(String loginUrl) {
        if (loginUrl == null || loginUrl.isEmpty()) return "";
        int idx = loginUrl.indexOf('?');
        if (idx < 0 || idx >= loginUrl.length() - 1) return "";
        String query = loginUrl.substring(idx + 1);

        Map<String, String> map = new HashMap<>();
        for (String pair : query.split("&")) {
            String[] kv = pair.split("=", 2);
            if (kv.length != 2) continue;
            String k = urlDecodeSafe(kv[0]);
            String v = urlDecodeSafe(kv[1]);
            map.put(k, v);
        }
        String raw = "SESSDATA=" + map.get("SESSDATA")
                + "; bili_jct=" + map.get("bili_jct")
                + "; DedeUserID=" + map.get("DedeUserID");
        return filterCookie(raw);
    }

    private String filterCookie(String cookie) {
        Map<String, String> map = new HashMap<>();
        for (String item : cookie.split(";")) {
            String[] kv = item.trim().split("=", 2);
            if (kv.length == 2) {
                map.put(kv[0], kv[1]);
            }
        }
        return "SESSDATA=" + map.get("SESSDATA")
                + "; bili_jct=" + map.get("bili_jct")
                + "; DedeUserID=" + map.get("DedeUserID");
    }

    private boolean isValidCookie(String cookie) {
        return cookie != null
                && !cookie.isEmpty()
                && !cookie.contains("SESSDATA=null")
                && !cookie.contains("bili_jct=null")
                && !cookie.contains("DedeUserID=null");
    }

    private String urlDecodeSafe(String text) {
        try {
            return URLDecoder.decode(text, StandardCharsets.UTF_8.name());
        } catch (Exception e) {
            return text;
        }
    }

    private void saveCookieToFile(String cookie) throws Exception {
        Path parent = COOKIE_PATH.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Files.write(COOKIE_PATH, cookie.getBytes());
    }

    private String loadCookieFromFile() {
        try {
            if (!Files.exists(COOKIE_PATH)) return null;
            return new String(Files.readAllBytes(COOKIE_PATH));
        } catch (Exception e) {
            return null;
        }
    }

    private UserInfo nav(String cookie) throws Exception {
        String url = "https://api.bilibili.com/x/web-interface/nav";
        Request req = new Request.Builder()
                .url(url)
                .header("User-Agent", userAgent)
                .header("Referer", "https://www.bilibili.com")
                .header("Cookie", cookie)
                .build();
        try (Response res = client.newCall(req).execute()) {
            if (!res.isSuccessful()) {
                return new UserInfo(false, null, null);
            }
            String body = res.body().string();
            JsonNode json = mapper.readTree(body);
            JsonNode data = json.get("data");
            boolean isLogin = data.get("isLogin").asBoolean(false);
            String uname = data.has("uname") ? data.get("uname").asText() : null;
            String face = data.has("face") ? data.get("face").asText() : null;
            return new UserInfo(isLogin, uname, face);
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
}

