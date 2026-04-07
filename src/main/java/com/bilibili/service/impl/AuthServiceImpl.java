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
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.io.ByteArrayOutputStream;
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
    private static final Path COOKIE_PATH = Paths.get("cookie.txt");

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
        String url = "https://passport.bilibili.com/x/passport-login/web/qrcode/poll?qrcode_key=" + key;
        Request req = new Request.Builder().url(url).get().build();

        try (Response res = client.newCall(req).execute()) {
            String body = res.body().string();
            JsonNode data = mapper.readTree(body).get("data");
            int code = data.get("code").asInt();
            String message = data.has("message") ? data.get("message").asText() : null;

            if (code == 0) {
                String cookie = extractCookie(res);
                saveCookieToFile(cookie);
                biliServiceImpl.updateCookie(cookie);

                UserInfo user = nav(cookie);
                return new QrLoginPollResponse(code, "登录成功", true, user);
            }

            String msg;
            if (code == 86101) msg = "等待扫码";
            else if (code == 86090) msg = "已扫码，请在手机确认";
            else if (code == 86038) msg = "二维码已过期";
            else msg = (message == null || message.isEmpty()) ? ("状态码: " + code) : message;

            return new QrLoginPollResponse(code, msg, false, null);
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
        Request req = new Request.Builder().url(url).get().build();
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
        StringBuilder sb = new StringBuilder();
        for (String c : cookies) {
            sb.append(c.split(";")[0]).append("; ");
        }
        return filterCookie(sb.toString());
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

    private void saveCookieToFile(String cookie) throws Exception {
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
}

