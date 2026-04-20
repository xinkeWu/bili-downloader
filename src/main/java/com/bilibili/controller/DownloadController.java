package com.bilibili.controller;

import com.bilibili.service.BiliService;
import com.bilibili.web.dto.DownloadSelectedRequest;
import com.bilibili.web.dto.DownloadStartResponse;
import com.bilibili.web.progress.ProgressHub;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import javax.annotation.Resource;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
/**
 * @Description 哔哩哔哩视频下载
 * @Author Demo
 * @Date 2026-03-18
 */
@RestController
public class DownloadController {
    @Resource
    private BiliService biliService;
    @Resource(name = "seriesExecutor")
    private ExecutorService seriesExecutor;
    @Resource
    private ProgressHub progressHub;
    // taskId -> 任务状态快照（用于暂停/继续/查询运行态）
    private final ConcurrentHashMap<String, DownloadTask> taskMap = new ConcurrentHashMap<>();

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
        DownloadTask task = new DownloadTask(taskId, bvid, new ArrayList<>(cids));
        taskMap.put(taskId, task);
        submitTask(task);
        return new DownloadStartResponse(taskId);
    }

    @PostMapping("/pause/{taskId}")
    public Map<String, Object> pauseTask(@PathVariable String taskId) {
        DownloadTask task = taskMap.get(taskId);
        Map<String, Object> result = new HashMap<>();
        if (task == null || task.future == null) {
            result.put("ok", false);
            result.put("message", "任务不存在或已结束");
            return result;
        }
        // 通过中断线程来暂停下载，具体中断处理在下载服务内部完成。
        task.status = "paused";
        boolean cancelled = task.future.cancel(true);
        result.put("ok", cancelled);
        result.put("message", cancelled ? "任务已暂停" : "暂停失败，任务可能已结束");
        return result;
    }

    @PostMapping("/resume/{taskId}")
    public Map<String, Object> resumeTask(@PathVariable String taskId) {
        DownloadTask task = taskMap.get(taskId);
        Map<String, Object> result = new HashMap<>();
        if (task == null) {
            result.put("ok", false);
            result.put("message", "任务不存在");
            return result;
        }
        if (!"paused".equals(task.status)) {
            result.put("ok", false);
            result.put("message", "当前任务不是暂停状态");
            return result;
        }
        // Avoid replaying stale paused snapshots when reconnecting SSE on resume.
        progressHub.clearTask(taskId);
        task.resumeCount++;
        submitTask(task);
        result.put("ok", true);
        result.put("message", "任务已继续");
        return result;
    }

    @GetMapping(path = "/progress/{taskId}", produces = "text/event-stream")
    public SseEmitter progress(@PathVariable String taskId) {
        // 前端通过 SSE 订阅指定任务的实时进度。
        return progressHub.subscribe(taskId);
    }

    @GetMapping("/task/running")
    public Map<String, Object> hasRunningTask() {
        boolean running = taskMap.values().stream().anyMatch(t -> "running".equals(t.status));
        Map<String, Object> result = new HashMap<>();
        result.put("running", running);
        return result;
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

    private void submitTask(DownloadTask task) {
        task.status = "running";
        // resumeCount>0 表示“继续下载”，用于避免重新推送初始态事件。
        boolean resumeMode = task.resumeCount > 0;
        task.future = seriesExecutor.submit(() -> {
            try {
                biliService.downloadSelected(task.taskId, task.bvid, task.cids, resumeMode);
                if ("running".equals(task.status)) {
                    task.status = "completed";
                }
            } catch (Exception e) {
                if ("running".equals(task.status)) {
                    task.status = "failed";
                }
            }
        });
    }

    private static class DownloadTask {
        private final String taskId;
        private final String bvid;
        private final List<Long> cids;
        private volatile Future<?> future;
        private volatile String status;
        private volatile int resumeCount;

        private DownloadTask(String taskId, String bvid, List<Long> cids) {
            this.taskId = taskId;
            this.bvid = bvid;
            this.cids = cids;
            this.status = "created";
            this.resumeCount = 0;
        }
    }
}
