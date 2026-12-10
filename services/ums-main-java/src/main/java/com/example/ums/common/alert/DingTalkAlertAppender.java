package com.example.ums.common.alert;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.ThrowableProxyUtil;
import ch.qos.logback.core.AppenderBase;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationListener;
import org.springframework.context.event.ContextRefreshedEvent;
import org.springframework.stereotype.Component;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * ERROR 日志告警 Appender：挂载到 Logback root Logger，自动捕获全部 {@code log.error}。
 *
 * <p>Logback 早于 Spring 上下文初始化，Appender 无法直接 @Autowired 依赖。故本类作为
 * Spring 组件，在容器就绪事件 {@link ContextRefreshedEvent} 中把自身 addAppender 到 root
 * Logger，从而既保留配置注入，又覆盖所有 log.error 场景（Web 全局异常兜底、定时任务、
 * AI 调用等），无需改动业务代码。
 *
 * <p>过滤：仅放行 level ≥ 配置级别（默认 ERROR）。为避免「告警通道自身日志再次触发告警」
 * 造成递归，跳过来源为本告警包的日志事件。
 */
@Component
@RequiredArgsConstructor
public class DingTalkAlertAppender extends AppenderBase<ILoggingEvent>
        implements ApplicationListener<ContextRefreshedEvent> {

    private static final Logger log = LoggerFactory.getLogger(DingTalkAlertAppender.class);

    /** 本告警包前缀：其日志事件不再触发告警，避免递归 */
    private static final String ALERT_PACKAGE_PREFIX = "com.example.ums.common.alert";

    private final AlertService alertService;
    private final AlertProperties props;

    private final AtomicBoolean registered = new AtomicBoolean(false);

    /** 触发级别（由配置解析，默认 ERROR） */
    private volatile Level threshold = Level.ERROR;

    @Override
    public void onApplicationEvent(ContextRefreshedEvent event) {
        // 防重复注册（父子容器可能多次触发 ContextRefreshedEvent）
        if (!registered.compareAndSet(false, true)) {
            return;
        }
        threshold = Level.toLevel(props.getLevel(), Level.ERROR);
        LoggerContext context = (LoggerContext) LoggerFactory.getILoggerFactory();
        context.getLogger(Logger.ROOT_LOGGER_NAME).addAppender(this);
        if (!isStarted()) {
            start();
        }
        log.info("ERROR 日志告警 Appender 已挂载到 root logger（级别 ≥ {}）", threshold);
    }

    @Override
    protected void append(ILoggingEvent event) {
        if (event == null) {
            return;
        }
        String loggerName = event.getLoggerName();
        // 跳过告警包自身日志，避免递归
        if (loggerName != null && loggerName.startsWith(ALERT_PACKAGE_PREFIX)) {
            return;
        }
        if (event.getLevel().toInt() < threshold.toInt()) {
            return;
        }
        String traceId = null;
        if (event.getMDCPropertyMap() != null) {
            traceId = event.getMDCPropertyMap().get("traceId");
        }
        String stackTrace = null;
        if (event.getThrowableProxy() != null) {
            stackTrace = ThrowableProxyUtil.asString(event.getThrowableProxy());
        }
        alertService.alertError(loggerName, event.getFormattedMessage(), traceId, stackTrace);
    }
}
