package com.bilibili.controller;

import com.bilibili.service.BiliService;
import org.springframework.web.bind.annotation.*;
import java.util.concurrent.ExecutorService;

import javax.annotation.Resource;
/**
 * @Description 哔哩哔哩视频下载
 * @Author Demo
 * @Date 2026-03-18
 */
@RestController
@RequestMapping("/bili")
public class DownloadController {
    @Resource
    private BiliService biliService;
    @Resource(name = "seriesExecutor")
    private ExecutorService seriesExecutor;

    // 批量下载整个视频集
    @GetMapping("/downloadSeries")
    public String downloadSeries(@RequestParam String input) {
        String bvid = extractBvid(input);

        seriesExecutor.submit(()->{
            try {
                biliService.downloadSeries(bvid);
            } catch (Exception e) {
                e.printStackTrace();
            }
        });

        return "任务已提交，后台下载中...";
    }

    // 提取 BV 号
    private String extractBvid(String input) {

        if (input == null) {
            return null;
        }

        // 如果本身就是 BV 号
        if (input.startsWith("BV")) {
            return input.trim();
        }

        // URL 解析
        int start = input.indexOf("BV");
        if (start == -1) {
            throw new RuntimeException("未找到BV号");
        }

        int end = start;
        while (end < input.length()) {
            char c = input.charAt(end);
            if (Character.isLetterOrDigit(c)) {
                end++;
            } else {
                break;
            }
        }

        return input.substring(start, end);
    }
}
