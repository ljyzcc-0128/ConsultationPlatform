package com.example.ums.config;

import com.github.benmanes.caffeine.cache.Caffeine;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.caffeine.CaffeineCacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

/**
 * 本地缓存配置（Caffeine）：
 * - 一期为单实例部署，Caffeine 内存缓存足够；后续多实例可平滑替换为 Redis CacheManager；
 * - 缓存粒度只覆盖「热点且更新频率低」的查询（信源视图 / 资讯详情），
 *   资讯入库（NewsIngestServiceImpl.ingest）成功后按 cacheNames 全量失效，保证新鲜度；
 * - 时间线（listTimeline）游标递进、参数组合多，不做缓存，避免低命中率占用内存。
 */
@Configuration
@EnableCaching
public class CacheConfig {

    @Bean
    public CacheManager cacheManager() {
        CaffeineCacheManager manager = new CaffeineCacheManager(
                "sourceLatest",  // 信源视图：每信源最新一条 + 总数，公开首页高频查询
                "newsDetail");   // 资讯详情：主表+正文+分析三表查询，详情页高频访问
        manager.setCaffeine(Caffeine.newBuilder()
                .expireAfterWrite(Duration.ofMinutes(10))
                .maximumSize(500)
                .recordStats());
        return manager;
    }
}
