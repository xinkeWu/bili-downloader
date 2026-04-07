package com.bilibili.controller;

import com.bilibili.service.BiliService;
import com.bilibili.web.dto.DownloadSelectedRequest;
import com.bilibili.web.dto.DownloadStartResponse;
import com.bilibili.web.progress.ProgressHub;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import javax.annotation.Resource;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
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
    @Resource
    private ProgressHub progressHub;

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

    // 仅解析分P列表（不下载）
    @GetMapping("/parseSeries")
    public Object parseSeries(@RequestParam String input) throws Exception {
        String bvid = extractBvid(input);
        return biliService.parseSeries(bvid);
    }

    // 下载勾选的分P（通过 cid 列表）
    @PostMapping("/downloadSelected")
    public DownloadStartResponse downloadSelected(@RequestBody DownloadSelectedRequest req) {
        String bvid = extractBvid(req.getInput());
        List<Long> cids = req.getCids();
        String taskId = UUID.randomUUID().toString();

        seriesExecutor.submit(() -> {
            try {
                biliService.downloadSelected(taskId, bvid, cids);
            } catch (Exception e) {
                e.printStackTrace();
            }
        });

        return new DownloadStartResponse(taskId);
    }

    @GetMapping(path = "/progress/{taskId}", produces = "text/event-stream")
    public SseEmitter progress(@PathVariable String taskId) {
        return progressHub.subscribe(taskId);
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
