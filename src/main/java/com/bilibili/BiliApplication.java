package com.bilibili;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 *  一键启动器
 *  访问：http://localhost:8080/bili/downloadSeries?input=视频链接
 */
@SpringBootApplication
public class BiliApplication {
    public static void main(String[] args) {
        SpringApplication.run(BiliApplication.class, args);
    }
}
