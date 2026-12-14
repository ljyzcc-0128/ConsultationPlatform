package com.example.ums.scheduler;

import com.example.ums.admin.dto.XxlJobInfo;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A~G 层排程清单与调度中心对照校验单元测试。 */
class AnalysisCrawlScheduleTest {

    @Test
    void entries_handlersUniquelyNamed() {
        List<AnalysisCrawlSchedule.Entry> entries = AnalysisCrawlSchedule.ENTRIES;
        assertFalse(entries.isEmpty());
        // handler 名称唯一，避免对照校验时串项
        long distinct = entries.stream().map(AnalysisCrawlSchedule.Entry::handler).distinct().count();
        assertEquals(entries.size(), distinct);
        entries.forEach(e -> {
            assertFalse(e.handler().isBlank(), "handler 不能为空");
            assertFalse(e.cron().isBlank(), "建议 cron 不能为空");
            assertFalse(e.layer().isBlank(), "层标识不能为空");
        });
    }

    @Test
    void pendingSources_placeholder() {
        List<AnalysisCrawlSchedule.PendingSource> pending = AnalysisCrawlSchedule.PENDING_SOURCES;
        assertEquals(5, pending.size());
        List<String> ids = pending.stream().map(AnalysisCrawlSchedule.PendingSource::sourceId).toList();
        assertTrue(ids.containsAll(List.of("INT-02", "INT-10", "INT-12", "INT-19", "P-20")));
    }

    @Test
    void check_allMissing_whenNothingRegistered() {
        List<AnalysisCrawlSchedule.CheckResult> results =
                AnalysisCrawlSchedule.check(AnalysisCrawlSchedule.ENTRIES, null);
        assertEquals(AnalysisCrawlSchedule.ENTRIES.size(), results.size());
        results.forEach(r -> {
            assertFalse(r.registered());
            assertEquals(AnalysisCrawlSchedule.CheckResult.MISSING, r.status());
        });
    }

    @Test
    void check_okWhenCronMatch_mismatchWhenCronDiffers() {
        AnalysisCrawlSchedule.Entry first = AnalysisCrawlSchedule.ENTRIES.get(0);
        AnalysisCrawlSchedule.Entry second = AnalysisCrawlSchedule.ENTRIES.get(1);

        XxlJobInfo okJob = job(first.handler(), first.cron());
        XxlJobInfo badCronJob = job(second.handler(), "0 0 0 * * ?");

        List<AnalysisCrawlSchedule.CheckResult> results =
                AnalysisCrawlSchedule.check(AnalysisCrawlSchedule.ENTRIES, List.of(okJob, badCronJob));

        AnalysisCrawlSchedule.CheckResult r0 = results.get(0);
        assertTrue(r0.registered());
        assertEquals(AnalysisCrawlSchedule.CheckResult.OK, r0.status());
        assertEquals(first.cron(), r0.actualCron());

        AnalysisCrawlSchedule.CheckResult r1 = results.get(1);
        assertTrue(r1.registered());
        assertEquals(AnalysisCrawlSchedule.CheckResult.CRON_MISMATCH, r1.status());
        assertEquals("0 0 0 * * ?", r1.actualCron());

        // 未注册项仍标记 MISSING
        assertEquals(AnalysisCrawlSchedule.CheckResult.MISSING, results.get(2).status());
    }

    private static XxlJobInfo job(String handler, String cron) {
        XxlJobInfo info = new XxlJobInfo();
        info.setExecutorHandler(handler);
        info.setScheduleConf(cron);
        return info;
    }
}
