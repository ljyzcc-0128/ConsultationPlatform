package com.example.ums.common.alert;

import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 统一告警服务：异步投递 + 滑动窗口限流 + 指纹去重 + markdown 格式化。
 *
 * <p>设计原则（见《日志告警接入钉钉群详细设计方案》）：
 * <ul>
 *   <li>异步：告警投递进独立线程池，队列满则丢弃，绝不阻塞业务线程；</li>
 *   <li>限流：滑动窗口统计每分钟发送数，超过阈值直接丢弃并记日志；</li>
 *   <li>去重：以「logger + 消息前 200 字」生成指纹，窗口内同指纹只发一次；</li>
 *   <li>静默降级：通道自身异常只记日志，不回抛业务。</li>
 * </ul>
 */
@Component
@EnableConfigurationProperties(AlertProperties.class)
@RequiredArgsConstructor
public class AlertService {

    private static final Logger log = LoggerFactory.getLogger(AlertService.class);

    /** 标题来源前缀（两服务共用同一 webhook，靠前缀区分） */
    private static final String SOURCE_PREFIX = "[ums-main]";
    /** 指纹中 message 截取长度 */
    private static final int FINGERPRINT_MSG_LEN = 200;
    /** 标题/摘要截取长度 */
    private static final int SUMMARY_LEN = 60;
    /** 去重表清理阈值（超过则清理过期项，避免无界增长） */
    private static final int DEDUP_MAP_CLEAN_THRESHOLD = 1000;

    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final AlertProperties props;
    private final DingTalkRobotClient robotClient;
    private final Environment environment;

    /** 异步投递线程池：单线程 + 有界队列，队列满抛 RejectedExecutionException 丢弃 */
    private final ThreadPoolExecutor executor = new ThreadPoolExecutor(
            1, 1, 60L, TimeUnit.SECONDS,
            new LinkedBlockingQueue<>(200),
            r -> {
                Thread t = new Thread(r, "ums-alert-sender");
                t.setDaemon(true);
                return t;
            },
            new ThreadPoolExecutor.AbortPolicy());

    /** 滑动窗口限流：保存最近一分钟内发送时间戳 */
    private final Deque<Long> sendTimestamps = new ArrayDeque<>();
    /** 指纹 → 上次发送时间戳（去重用） */
    private final ConcurrentHashMap<String, Long> dedupMap = new ConcurrentHashMap<>();
    /** 丢弃计数（限流 / 队列满），便于观测 */
    private final AtomicLong droppedCount = new AtomicLong();

    /**
     * 上报 ERROR 日志告警（由 {@link DingTalkAlertAppender} 调用）。
     *
     * @param loggerName 日志来源 logger
     * @param message    日志消息（已格式化）
     * @param traceId    MDC 中的 traceId（可空）
     * @param stackTrace 异常堆栈（可空）
     */
    public void alertError(String loggerName, String message, String traceId, String stackTrace) {
        if (!props.isEnabled()) {
            return;
        }
        String summary = firstLine(message, SUMMARY_LEN);
        String title = "[告警][ERROR] " + SOURCE_PREFIX + envTag() + " " + summary;

        StringBuilder md = new StringBuilder();
        md.append("### ").append(title).append("\n");
        md.append("> 时间: ").append(now()).append("\n");
        md.append("> Logger: ").append(nvl(loggerName)).append("\n");
        md.append("> traceId: ").append(nvl(traceId)).append("\n");
        md.append("> 消息: ").append(nvl(message)).append("\n");
        String stack = truncateStack(stackTrace);
        if (stack != null) {
            md.append("\n**堆栈(前").append(props.getStackLines()).append("行):**\n");
            md.append("```\n").append(stack).append("\n```");
        }
        String fingerprint = "error|" + nvl(loggerName) + "|" + truncate(message, FINGERPRINT_MSG_LEN);
        send(title, md.toString(), fingerprint);
    }

    /**
     * 上报定时任务失败告警（由各 Job 失败分支显式调用）。
     *
     * @param jobName      任务名（如 supplychain-crawl）
     * @param errorMessage 失败原因
     */
    public void alertTaskFailure(String jobName, String errorMessage) {
        if (!props.isEnabled()) {
            return;
        }
        String title = "[告警][任务失败] " + SOURCE_PREFIX + " " + nvl(jobName);
        StringBuilder md = new StringBuilder();
        md.append("### ").append(title).append("\n");
        md.append("> 时间: ").append(now()).append("\n");
        md.append("> 任务: ").append(nvl(jobName)).append("\n");
        md.append("> 失败原因: ").append(truncate(errorMessage, 500)).append("\n");
        String fingerprint = "task|" + nvl(jobName);
        send(title, md.toString(), fingerprint);
    }

    /**
     * 通用告警发送：限流 + 去重 + 异步投递。
     *
     * @param title       消息标题
     * @param markdown    markdown 正文
     * @param fingerprint 去重指纹
     */
    public void send(String title, String markdown, String fingerprint) {
        if (!props.isEnabled()) {
            return;
        }
        if (!allowByRateLimit()) {
            droppedCount.incrementAndGet();
            log.warn("告警被限流丢弃（>{} 条/分钟）: {}", props.getRateLimitPerMinute(), title);
            return;
        }
        if (!allowByDedup(fingerprint)) {
            log.debug("告警被去重丢弃（窗口 {}s）: {}", props.getDedupWindowSeconds(), title);
            return;
        }
        try {
            executor.execute(() -> robotClient.sendMarkdown(title, markdown));
        } catch (java.util.concurrent.RejectedExecutionException e) {
            droppedCount.incrementAndGet();
            log.warn("告警线程池队列已满，丢弃: {}", title);
        }
    }

    /** 滑动窗口限流判断：先清理过期时间戳，再判断是否超限 */
    private synchronized boolean allowByRateLimit() {
        long now = System.currentTimeMillis();
        long windowStart = now - 60_000L;
        while (!sendTimestamps.isEmpty() && sendTimestamps.peekFirst() < windowStart) {
            sendTimestamps.pollFirst();
        }
        if (sendTimestamps.size() >= props.getRateLimitPerMinute()) {
            return false;
        }
        sendTimestamps.addLast(now);
        return true;
    }

    /** 指纹去重判断：窗口内同指纹返回 false */
    private boolean allowByDedup(String fingerprint) {
        if (fingerprint == null || fingerprint.isBlank()) {
            return true;
        }
        long now = System.currentTimeMillis();
        long windowMillis = props.getDedupWindowSeconds() * 1000L;
        Long last = dedupMap.get(fingerprint);
        if (last != null && now - last < windowMillis) {
            return false;
        }
        if (dedupMap.size() > DEDUP_MAP_CLEAN_THRESHOLD) {
            dedupMap.entrySet().removeIf(e -> now - e.getValue() >= windowMillis);
        }
        dedupMap.put(fingerprint, now);
        return true;
    }

    /** 环境标识：优先取配置 ums.alert.env，为空时取当前激活的 Spring profile */
    private String envTag() {
        String env = props.getEnv();
        if (env == null || env.isBlank()) {
            String[] profiles = environment.getActiveProfiles();
            env = profiles.length > 0 ? profiles[0] : "default";
        }
        return "[" + env + "]";
    }

    private String truncateStack(String stackTrace) {
        if (stackTrace == null || stackTrace.isBlank()) {
            return null;
        }
        String[] lines = stackTrace.split("\r?\n");
        int max = Math.max(1, props.getStackLines());
        if (lines.length <= max) {
            return stackTrace;
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < max; i++) {
            if (i > 0) {
                sb.append("\n");
            }
            sb.append(lines[i]);
        }
        sb.append("\n... （共 ").append(lines.length).append(" 行，已截断）");
        return sb.toString();
    }

    private String firstLine(String text, int max) {
        if (text == null || text.isBlank()) {
            return "(无消息)";
        }
        String first = text.split("\r?\n", 2)[0];
        return truncate(first, max);
    }

    private String now() {
        return LocalDateTime.now().format(TIME_FMT);
    }

    private String nvl(String value) {
        return value == null || value.isBlank() ? "-" : value;
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return "";
        }
        return value.length() > max ? value.substring(0, max) : value;
    }
}
