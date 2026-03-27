package com.bilibili;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 *  一键启动器
 *  访问：http://localhost:8080/bili/downloadSeries?input=视频链接
 *
 *  http://localhost:8080/bili/downloadSeries?input=https://www.bilibili.com/video/BV1p1n8zdEAk/?spm_id_from=333.337.search-card.all.click&vd_source=1553f402739fc3cc9e3c1d12355aace7
 *
 *
 *  https://www.gyan.dev/ffmpeg/builds/
 */
@SpringBootApplication
public class BiliApplication {
    public static void main(String[] args) {
        SpringApplication.run(BiliApplication.class, args);
    }
}
