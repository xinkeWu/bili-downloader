package com.bilibili.web.progress;

public class ProgressEvent {
    private String taskId;
    private long cid;
    private int percent; // 0-100
    private String status; // downloading/merging/done/error
    private String message;

    public ProgressEvent() {}

    public ProgressEvent(String taskId, long cid, int percent, String status, String message) {
        this.taskId = taskId;
        this.cid = cid;
        this.percent = percent;
        this.status = status;
        this.message = message;
    }

    public String getTaskId() {
        return taskId;
    }

    public void setTaskId(String taskId) {
        this.taskId = taskId;
    }

    public long getCid() {
        return cid;
    }

    public void setCid(long cid) {
        this.cid = cid;
    }

    public int getPercent() {
        return percent;
    }

    public void setPercent(int percent) {
        this.percent = percent;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public String getMessage() {
        return message;
    }

    public void setMessage(String message) {
        this.message = message;
    }
}

