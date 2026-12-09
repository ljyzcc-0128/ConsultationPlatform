package com.example.ums.push.web;

import com.example.ums.push.jingcai.JingcaiBannerRenderer;
import com.example.ums.push.jingcai.NewsDigestService;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import lombok.RequiredArgsConstructor;

import java.time.Duration;

/**
 * 晶彩卡片封面图公网接口。
 *
 * <p>钉钉卡片 markdown 的图片只认 http(s) URL，故对 {@code bannerDelivery=URL} 场景
 * 提供免登可访问的实时渲染接口（已加入安全白名单）。前端域名下 /api 已反代到本服务，
 * 钉钉客户端拉图时即命中此处。
 *
 * <p>{@code type=news}（每日精选封面，默认）/ {@code type=supply}（供应链日报封面）/
 * {@code type=card}（资讯每日精选整卡图：头图 + 序号资讯合成为一张图，供机器人卡片正文嵌入）。
 */
@RestController
@RequestMapping("/api/public/jingcai")
@RequiredArgsConstructor
public class JingcaiBannerController {

    private final JingcaiBannerRenderer bannerRenderer;
    private final NewsDigestService newsDigestService;

    /** 返回图片 PNG（按类型渲染），缓存 1 小时 */
    @GetMapping(value = "/banner", produces = MediaType.IMAGE_PNG_VALUE)
    public ResponseEntity<byte[]> banner(@RequestParam(name = "type", defaultValue = "news") String type) {
        byte[] png;
        if ("card".equalsIgnoreCase(type)) {
            png = bannerRenderer.renderNewsCard(newsDigestService.buildItems());
        } else if ("supply".equalsIgnoreCase(type)) {
            png = bannerRenderer.renderSupplyDigest();
        } else {
            png = bannerRenderer.renderDailyDigest();
        }
        if (png == null || png.length == 0) {
            return ResponseEntity.internalServerError().build();
        }
        return ResponseEntity.ok()
                .contentType(MediaType.IMAGE_PNG)
                .cacheControl(CacheControl.maxAge(Duration.ofHours(1)).cachePublic())
                .body(png);
    }
}
