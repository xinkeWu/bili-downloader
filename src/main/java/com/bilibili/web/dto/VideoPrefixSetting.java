package com.bilibili.web.dto;

public class VideoPrefixSetting {
    private boolean prefix;

    public VideoPrefixSetting() {
    }

    public VideoPrefixSetting(boolean prefix) {
        this.prefix = prefix;
    }

    public boolean isPrefix() {
        return prefix;
    }

    public void setPrefix(boolean prefix) {
        this.prefix = prefix;
    }
}
