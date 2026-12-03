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
 * - 核心 2 / 上限 4 线程：限制大模型并发防打爆配额（deepseek-v4.1-flash 为推理模型，单条耗时更长）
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

    /**
     * 分析中心综述刷新专用单线程池（方案 C 事件触发入口）。
     * 单线程串行化触发，与 AI 加工池隔离避免互相挤占 GLM 并发；队列满直接丢弃
     * （不阻塞采集/加工线程），靠 service 内部防重入 + digest 缓存 + 定时任务兜底，
     * 丢弃不会丢最终结果。
     */
    @Bean("analysisBriefExecutor")
    public ThreadPoolTaskExecutor analysisBriefExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(1);
        executor.setMaxPoolSize(1);
        executor.setQueueCapacity(100);
        executor.setThreadNamePrefix("analysis-brief-");
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.DiscardPolicy());
        executor.initialize();
        return executor;
    }
}
