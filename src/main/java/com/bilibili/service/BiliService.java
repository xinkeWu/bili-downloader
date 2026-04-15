package com.bilibili.service;

/**
 * @Description BiliService
 * @Author Demo
 * @Date 2026-03-18
 */
public interface BiliService {
    /**
     * 多线程下载
     */
    void downloadSeries(String bvid) throws Exception;

    /**
     * 仅解析视频信息与分P列表，不触发下载。
     */
    com.bilibili.web.dto.SeriesParseResult parseSeries(String bvid) throws Exception;

    /**
     * 下载指定分P（通过 cid 列表选择）。
     */
    void downloadSelected(String taskId, String bvid, java.util.List<Long> cids, boolean resumeMode) throws Exception;
}
