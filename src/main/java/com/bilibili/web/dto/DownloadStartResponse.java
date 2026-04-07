package com.bilibili.web.dto;

public class DownloadStartResponse {
    private String taskId;

    public DownloadStartResponse() {}

    public DownloadStartResponse(String taskId) {
        this.taskId = taskId;
    }

    public String getTaskId() {
        return taskId;
    }

    public void setTaskId(String taskId) {
        this.taskId = taskId;
    }
}

