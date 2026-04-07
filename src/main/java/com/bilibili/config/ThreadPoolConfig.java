package com.bilibili.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * @Description 线程配置
 * @Author Demo
 * @Date 2026-03-19
 */
@Configuration
public class ThreadPoolConfig {
    @Value("${threads.num:3}")
    private int numThreads;
    @Value("${threads.series:2}")
    private int seriesThreads;

    @Bean
    public ExecutorService downloadExecutor() {
        return Executors.newFixedThreadPool(numThreads);
    }

    @Bean
    public ExecutorService seriesExecutor() {
        return Executors.newFixedThreadPool(seriesThreads);
    }
}
