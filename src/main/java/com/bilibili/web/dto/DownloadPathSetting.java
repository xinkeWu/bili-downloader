package com.bilibili.web.dto;

public class DownloadPathSetting {
    private String path;

    public DownloadPathSetting() {}

    public DownloadPathSetting(String path) {
        this.path = path;
    }

    public String getPath() {
        return path;
    }

    public void setPath(String path) {
        this.path = path;
    }
}
