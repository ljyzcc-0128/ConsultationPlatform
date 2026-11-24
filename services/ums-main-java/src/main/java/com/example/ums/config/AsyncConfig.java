package com.example.ums.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.ThreadPoolExecutor;

/**
 * 进程内异步配置（替代原 RabbitMQ content.parsed 队列的异步削峰职责）。
 *
 * AI 加工走独立线程池，采集入库请求不被 GLM 调用阻塞：
 * - 核心 2 / 上限 4 线程：限制 GLM 并发防打爆配额（glm-4-flash 单条 2~10s）
 * - 队列 1000：采集批次瞬时洪峰缓冲；超过后 CallerRuns 兜底（退化为入库请求内同步加工，不丢任务）
 */
@Configuration
@EnableAsync
public class AsyncConfig {

    @Bean("aiEnrichExecutor")
    public ThreadPoolTaskExecutor aiEnrichExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(4);
        executor.setQueueCapacity(1000);
        executor.setThreadNamePrefix("ai-enrich-");
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.CallerRunsPolicy());
        executor.initialize();
        return executor;
    }
}
