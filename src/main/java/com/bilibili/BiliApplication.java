package com.bilibili;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 *  一键启动器
 */
@SpringBootApplication
public class BiliApplication {
    public static void main(String[] args) {
        SpringApplication.run(BiliApplication.class, args);
        System.out.println("启动成功！访问地址: http://localhost:8080/bili");
    }
}
