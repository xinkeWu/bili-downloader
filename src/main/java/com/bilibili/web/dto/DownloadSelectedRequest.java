package com.bilibili.web.dto;

import java.util.List;

public class DownloadSelectedRequest {
    private String input;
    private List<Long> cids;

    public DownloadSelectedRequest() {}

    public String getInput() {
        return input;
    }

    public void setInput(String input) {
        this.input = input;
    }

    public List<Long> getCids() {
        return cids;
    }

    public void setCids(List<Long> cids) {
        this.cids = cids;
    }
}

