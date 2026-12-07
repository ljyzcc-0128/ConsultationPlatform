package com.example.ums.content.service;

import com.example.ums.content.AnalysisBriefProperties;
import com.example.ums.content.service.DimensionDailyBriefService.GenerationReport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.util.List;

import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 分析中心综述事件触发入口单测：验证委托给 service（非 force）、异常吞掉不影响主流程。
 * （纯单测无 Spring 上下文，@Async 不生效，方法在测试线程同步执行，便于断言。）
 */
@ExtendWith(MockitoExtension.class)
class DimensionBriefTriggerTest {

    @Mock
    private DimensionDailyBriefService briefService;

    @Mock
    private AnalysisBriefProperties briefProperties;

    @InjectMocks
    private DimensionBriefTrigger trigger;

    private GenerationReport okReport() {
        return new GenerationReport(LocalDate.now(), false, 4, 0, 0, 0, List.of());
    }

    @Test
    void delegatesToGenerateForLatest_nonForce() {
        when(briefService.generateForLatest(false)).thenReturn(okReport());

        trigger.triggerAfterChange("analysis-written");

        // 触发为异步调度（自带单线程调度器），用 timeout 等待生成任务完成后再断言
        verify(briefService, timeout(2000)).generateForLatest(false);
        // 事件触发永远不应强制重生成（force 只给管理端补跑）
        verify(briefService, never()).generateForLatest(true);
    }

    @Test
    void skippedReport_isHandledWithoutThrowing() {
        when(briefService.generateForLatest(false))
                .thenReturn(new GenerationReport(null, true, 0, 0, 0, 4, List.of("LLM 未配置")));

        trigger.triggerAfterChange("batch-ingested");

        verify(briefService, timeout(2000)).generateForLatest(false);
    }

    @Test
    void swallowsServiceException_doesNotPropagate() {
        when(briefService.generateForLatest(false)).thenThrow(new RuntimeException("boom"));

        // 不应抛出：采集/加工主流程不能因综述触发失败而中断
        trigger.triggerAfterChange("analysis-written");

        verify(briefService, timeout(2000)).generateForLatest(false);
    }
}
