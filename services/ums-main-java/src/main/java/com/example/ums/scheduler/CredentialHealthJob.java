package com.example.ums.scheduler;

import com.example.ums.common.alert.AlertService;
import com.xxl.job.core.context.XxlJobHelper;
import com.xxl.job.core.handler.annotation.XxlJob;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * 信源登录态巡检任务：调用 Python 爬虫 {@code POST /internal/health/credential}，
 * 对 SMM / 卓创 SCI99 / S&P Global Connect 的登录态做「主动临期预警」。
 *
 * <p>与采集失败时的「被动失效即报」互补：巡检发现会话即将过期或已失效时，由爬虫侧
 * 统一发钉钉告警，避免登录态静默过期导致次日采集中断。建议每日定时执行一次。
 *
 * <p>XXL-JOB 任务名：{@code credentialHealthJob}。
 */
@Component
public class CredentialHealthJob {

    private static final Logger log = LoggerFactory.getLogger(CredentialHealthJob.class);

    private final CrawlerProperties props;
    private final AlertService alertService;
    private final RestClient restClient;

    public CredentialHealthJob(CrawlerProperties props, AlertService alertService) {
        this.props = props;
        this.alertService = alertService;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(props.getConnectTimeoutSeconds() * 1000);
        factory.setReadTimeout(props.getResponseTimeoutSeconds() * 1000);
        this.restClient = RestClient.builder().requestFactory(factory).build();
    }

    @XxlJob("credentialHealthJob")
    public void run() {
        String base = props.getBaseUrl();
        if (base == null || base.isBlank()) {
            String msg = "未配置爬虫地址 ums.crawler.base-url（环境变量 UMS_CRAWLER_BASEURL）";
            alertService.alertTaskFailure("credentialHealthJob", msg);
            XxlJobHelper.handleFail(msg);
            return;
        }
        String url = base.replaceAll("/+$", "") + "/internal/health/credential";
        try {
            String body = restClient.post().uri(url).retrieve().body(String.class);
            log.info("信源登录态巡检完成: {}", body);
            XxlJobHelper.handleSuccess(body == null ? "ok" : body);
        } catch (RestClientException e) {
            log.error("信源登录态巡检失败: {}", e.getMessage(), e);
            alertService.alertTaskFailure("credentialHealthJob", "巡检失败: " + e.getMessage());
            XxlJobHelper.handleFail("巡检失败: " + e.getMessage());
        }
    }
}
