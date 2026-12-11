package com.example.ums.common.alert;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * AlertService 单元测试：限流、指纹去重、开关短路。
 *
 * <p>以 Mockito 替身 {@link DingTalkRobotClient} 断言实际投递次数，异步投递用
 * {@code timeout} 等待，避免与线程池竞态。
 */
class AlertServiceTest {

    private final DingTalkRobotClient robotClient = mock(DingTalkRobotClient.class);
    private final MockEnvironment environment = new MockEnvironment();

    private AlertProperties enabledProps() {
        AlertProperties props = new AlertProperties();
        props.setEnabled(true);
        return props;
    }

    /** 超出每分钟上限的告警被丢弃：上限 1，连发 2 条只投递 1 条 */
    @Test
    void rateLimitDropsExcess() {
        AlertProperties props = enabledProps();
        props.setRateLimitPerMinute(1);
        AlertService service = new AlertService(props, robotClient, environment);

        service.send("t1", "m1", "fp1");
        service.send("t2", "m2", "fp2");

        verify(robotClient, timeout(2000).times(1)).sendMarkdown(anyString(), anyString());
    }

    /** 相同指纹在去重窗口内只发一次 */
    @Test
    void dedupSuppressesRepeatedFingerprint() {
        AlertProperties props = enabledProps();
        props.setRateLimitPerMinute(15);
        props.setDedupWindowSeconds(60);
        AlertService service = new AlertService(props, robotClient, environment);

        service.send("same", "body", "fingerprint-A");
        service.send("same", "body", "fingerprint-A");

        verify(robotClient, timeout(2000).times(1)).sendMarkdown(anyString(), anyString());
    }

    /** 不同指纹不会被去重（去重只针对相同指纹） */
    @Test
    void distinctFingerprintsBothSent() {
        AlertProperties props = enabledProps();
        props.setRateLimitPerMinute(15);
        AlertService service = new AlertService(props, robotClient, environment);

        service.send("a", "body-a", "fp-a");
        service.send("b", "body-b", "fp-b");

        verify(robotClient, timeout(2000).times(2)).sendMarkdown(anyString(), anyString());
    }

    /** 总开关关闭时不投递任何告警 */
    @Test
    void disabledDoesNotSend() {
        AlertProperties props = new AlertProperties();
        props.setEnabled(false);
        AlertService service = new AlertService(props, robotClient, environment);

        service.alertError("com.example.Logger", "boom", null, null);
        service.alertTaskFailure("someJob", "fail");

        verify(robotClient, never()).sendMarkdown(anyString(), anyString());
    }
}
