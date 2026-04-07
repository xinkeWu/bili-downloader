package com.bilibili.web.dto;

public class QrLoginStartResponse {
    private String key;
    private String qrDataUrl; // data:image/png;base64,...

    public QrLoginStartResponse() {}

    public QrLoginStartResponse(String key, String qrDataUrl) {
        this.key = key;
        this.qrDataUrl = qrDataUrl;
    }

    public String getKey() {
        return key;
    }

    public void setKey(String key) {
        this.key = key;
    }

    public String getQrDataUrl() {
        return qrDataUrl;
    }

    public void setQrDataUrl(String qrDataUrl) {
        this.qrDataUrl = qrDataUrl;
    }
}

