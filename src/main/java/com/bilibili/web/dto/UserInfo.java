package com.bilibili.web.dto;

public class UserInfo {
    private boolean login;
    private String uname;
    private String face;

    public UserInfo() {}

    public UserInfo(boolean login, String uname, String face) {
        this.login = login;
        this.uname = uname;
        this.face = face;
    }

    public boolean isLogin() {
        return login;
    }

    public void setLogin(boolean login) {
        this.login = login;
    }

    public String getUname() {
        return uname;
    }

    public void setUname(String uname) {
        this.uname = uname;
    }

    public String getFace() {
        return face;
    }

    public void setFace(String face) {
        this.face = face;
    }
}

