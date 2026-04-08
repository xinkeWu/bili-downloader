package com.bilibili.controller;

import com.bilibili.service.DownloadPathService;
import com.bilibili.web.dto.DownloadPathSetting;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import javax.annotation.Resource;
/**
 * @Description 下载配置
 * @Author Demo
 * @Date 2026-03-18
 */
@RestController
@RequestMapping("/settings")
public class SettingsController {

    @Resource
    private DownloadPathService downloadPathService;

    @GetMapping("/download-path")
    public DownloadPathSetting getDownloadPath() {
        return new DownloadPathSetting(downloadPathService.getPath());
    }

    @PostMapping("/download-path")
    public DownloadPathSetting setDownloadPath(@RequestBody DownloadPathSetting body) {
        try {
            downloadPathService.setPath(body.getPath());
            return new DownloadPathSetting(downloadPathService.getPath());
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        } catch (RuntimeException e) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, e.getMessage());
        }
    }
}
