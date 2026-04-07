package com.bilibili.web.dto;

public class QrLoginPollResponse {
    private int code;
    private String message;
    private boolean login;
    private UserInfo user;

    public QrLoginPollResponse() {}

    public QrLoginPollResponse(int code, String message, boolean login, UserInfo user) {
        this.code = code;
        this.message = message;
        this.login = login;
        this.user = user;
    }

    public int getCode() {
        return code;
    }

    public void setCode(int code) {
        this.code = code;
    }

    public String getMessage() {
        return message;
    }

    public void setMessage(String message) {
        this.message = message;
    }

    public boolean isLogin() {
        return login;
    }

    public void setLogin(boolean login) {
        this.login = login;
    }

    public UserInfo getUser() {
        return user;
    }

    public void setUser(UserInfo user) {
        this.user = user;
    }
}

