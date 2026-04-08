package com.bilibili.controller;

import com.bilibili.service.AuthService;
import com.bilibili.web.dto.QrLoginPollResponse;
import com.bilibili.web.dto.QrLoginStartResponse;
import com.bilibili.web.dto.UserInfo;
import org.springframework.web.bind.annotation.*;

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
    public QrLoginStartResponse start() throws Exception {
        return authService.startQrLogin();
    }

    @GetMapping("/login/poll")
    public QrLoginPollResponse poll(@RequestParam String key) throws Exception {
        return authService.pollQrLogin(key);
    }

    @PostMapping("/logout")
    public void logout() {
        authService.logout();
    }
}

