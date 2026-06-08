package com.bilibili.controller;

import com.bilibili.service.DownloadPathService;
import com.bilibili.service.ThemeService;
import com.bilibili.service.VideoPrefixService;
import com.bilibili.web.dto.DownloadPathSetting;
import com.bilibili.web.dto.ThemeSetting;
import com.bilibili.web.dto.VideoPrefixSetting;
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
    @Resource
    private DownloadController downloadController;
    @Resource
    private ThemeService themeService;
    @Resource
    private VideoPrefixService videoPrefixService;

    @GetMapping("/video-prefix")
    public VideoPrefixSetting getVideoPrefix() {
        return new VideoPrefixSetting(videoPrefixService.isPrefix());
    }

    @PostMapping("/video-prefix")
    public VideoPrefixSetting setVideoPrefix(@RequestBody VideoPrefixSetting body) {
        try {
            videoPrefixService.setPrefix(body.isPrefix());
            return new VideoPrefixSetting(videoPrefixService.isPrefix());
        } catch (RuntimeException e) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, e.getMessage());
        }
    }

    @GetMapping("/theme")
    public ThemeSetting getTheme() {
        return new ThemeSetting(themeService.getTheme());
    }

    @PostMapping("/theme")
    public ThemeSetting setTheme(@RequestBody ThemeSetting body) {
        try {
            themeService.setTheme(body.getTheme());
            return new ThemeSetting(themeService.getTheme());
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        } catch (RuntimeException e) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, e.getMessage());
        }
    }

    @GetMapping("/download-path")
    public DownloadPathSetting getDownloadPath() {
        return new DownloadPathSetting(downloadPathService.getPath());
    }

    @PostMapping("/download-path")
    public DownloadPathSetting setDownloadPath(@RequestBody DownloadPathSetting body) {
        try {
            Object running = downloadController.hasRunningTask().get("running");
            if (Boolean.TRUE.equals(running)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "当前存在下载任务");
            }
            downloadPathService.setPath(body.getPath());
            return new DownloadPathSetting(downloadPathService.getPath());
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        } catch (RuntimeException e) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, e.getMessage());
        }
    }
}
