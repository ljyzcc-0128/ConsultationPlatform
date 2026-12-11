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

    /** 任务失败连续计数与冷却状态（按任务名隔离；单实例内存态） */
    private final ConcurrentHashMap<String, FailureState> failureStates = new ConcurrentHashMap<>();

    /** 信源失败连续计数与冷却状态（按信源编码隔离；单实例内存态） */
    private final ConcurrentHashMap<String, FailureState> sourceFailureStates = new ConcurrentHashMap<>();
    /** 信源状态在计数表中的 key 前缀（与任务名隔离，避免同名冲突） */
    private static final String SOURCE_STATE_PREFIX = "source:";

    /** 单任务失败计数状态 */
    private static final class FailureState {
        /** 连续失败次数 */
        int consecutive;
        /** 最近一次失败时间（毫秒） */
        long lastFailureAt;
        /** 最近一次告警时间（毫秒），0 表示从未告警 */
        long lastAlertAt;
    }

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
     * <p>防抖动 + 冷却：连续失败达到 {@code ums.alert.failure-threshold} 次才放行；
     * 放行后 {@code failure-cooldown-seconds} 内不再重复告警；距上次失败超过
     * {@code failure-reset-seconds} 视为已恢复，计数清零。避免单次抖动误报与持续故障刷屏。
     *
     * @param jobName      任务名（如 crawlScheduledJob）
     * @param errorMessage 失败原因
     */
    public void alertTaskFailure(String jobName, String errorMessage) {
        if (!props.isEnabled()) {
            return;
        }
        if (allowAlert(jobName, Math.max(1, props.getFailureThreshold()),
                failureStates, "任务 " + jobName) == 0) {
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
     * 上报信源抓取失败告警（信源级粒度，按信源编码隔离计数）。
     *
     * <p>用于「资讯信源」：同一信源连续失败达到 {@code ums.alert.source-failure-threshold}
     * 次（默认 2，即"二次抓取失败"）才放行；放行后冷却期内不重复，避免持续故障刷屏。
     * 与任务级 {@link #alertTaskFailure} 共用冷却 / 复位参数，但计数相互独立；
     * 判定逐轮调用（每轮采集一次），未达门槛仅记日志。
     *
     * @param sourceCode   信源编码（如 CN-13）
     * @param sourceName   信源名称（可空，缺失时仅展示编码）
     * @param errorMessage 失败原因（取该轮首个失败明细）
     */
    public void alertSourceFailure(String sourceCode, String sourceName, String errorMessage) {
        if (!props.isEnabled()) {
            return;
        }
        int consecutive = allowAlert(SOURCE_STATE_PREFIX + nvl(sourceCode),
                Math.max(1, props.getSourceFailureThreshold()), sourceFailureStates,
                "信源 " + nvl(sourceCode));
        if (consecutive == 0) {
            return;
        }
        String name = (sourceName == null || sourceName.isBlank()) ? "未知名称" : sourceName;
        String label = name + "(" + nvl(sourceCode) + ")";
        String title = "[告警][信源失败] " + SOURCE_PREFIX + " " + label;
        StringBuilder md = new StringBuilder();
        md.append("### ").append(title).append("\n");
        md.append("> 时间: ").append(now()).append("\n");
        md.append("> 信源: ").append(label).append("\n");
        md.append("> 连续失败: ").append(consecutive).append(" 轮\n");
        md.append("> 失败原因: ").append(truncate(errorMessage, 500)).append("\n");
        String fingerprint = "source|" + nvl(sourceCode);
        send(title, md.toString(), fingerprint);
    }

    /**
     * 失败告警门控（防抖动 + 冷却），任务级与信源级共用；状态按 key 隔离存于各自计数表。
     *
     * @return 放行时返回连续失败次数；返回 0 表示本次不告警（未达门槛 / 处于冷却期）
     */
    private int allowAlert(String key, int threshold,
                           ConcurrentHashMap<String, FailureState> states, String label) {
        long now = System.currentTimeMillis();
        long cooldownMillis = props.getFailureCooldownSeconds() * 1000L;
        long resetMillis = props.getFailureResetSeconds() * 1000L;
        FailureState st = states.computeIfAbsent(key, k -> new FailureState());
        synchronized (st) {
            // 静默期已过：视为故障已恢复，重新计数
            if (st.lastFailureAt > 0 && now - st.lastFailureAt > resetMillis) {
                st.consecutive = 0;
            }
            st.consecutive++;
            st.lastFailureAt = now;
            if (st.consecutive < threshold) {
                log.info("{} 第 {} 次连续失败（门槛 {}），暂不告警", label, st.consecutive, threshold);
                return 0;
            }
            if (st.lastAlertAt > 0 && now - st.lastAlertAt < cooldownMillis) {
                log.info("{} 连续失败 {} 次，处于告警冷却期（{}s），暂不重复告警",
                        label, st.consecutive, props.getFailureCooldownSeconds());
                return 0;
            }
            st.lastAlertAt = now;
            return st.consecutive;
        }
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
