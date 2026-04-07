package com.bilibili.service;

import com.bilibili.web.dto.QrLoginPollResponse;
import com.bilibili.web.dto.QrLoginStartResponse;
import com.bilibili.web.dto.UserInfo;

public interface AuthService {
    UserInfo me();
    QrLoginStartResponse startQrLogin() throws Exception;
    QrLoginPollResponse pollQrLogin(String key) throws Exception;
    void logout();
}

