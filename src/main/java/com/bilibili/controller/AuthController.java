package com.bilibili.controller;

import com.bilibili.service.AuthService;
import com.bilibili.web.dto.QrLoginPollResponse;
import com.bilibili.web.dto.QrLoginStartResponse;
import com.bilibili.web.dto.UserInfo;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import javax.annotation.Resource;
/**
 * @Description 认证
 * @Author Demo
 * @Date 2026-03-18
 */
@RestController
@RequestMapping("/auth")
public class AuthController {

    @Resource
    private AuthService authService;

    @GetMapping("/me")
    public UserInfo me() {
        return authService.me();
    }

    @PostMapping("/login/start")
    public QrLoginStartResponse start() {
        try {
            return authService.startQrLogin();
        } catch (Throwable e) {
            String msg = e.getMessage() == null ? "获取二维码失败，请检查网络后重试" : e.getMessage();
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, msg, e);
        }
    }

    @GetMapping("/login/poll")
    public QrLoginPollResponse poll(@RequestParam String key) {
        try {
            return authService.pollQrLogin(key);
        } catch (Throwable e) {
            String msg = e.getMessage() == null ? "轮询登录状态失败，请稍后重试" : e.getMessage();
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, msg, e);
        }
    }

    @PostMapping("/logout")
    public void logout() {
        authService.logout();
    }
}

