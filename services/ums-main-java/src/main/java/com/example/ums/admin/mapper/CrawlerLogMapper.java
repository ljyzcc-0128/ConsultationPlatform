package com.example.ums.admin.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.ums.admin.model.CpCrawlerLog;
import org.apache.ibatis.annotations.Mapper;

/** 爬虫任务日志 Mapper。 */
@Mapper
public interface CrawlerLogMapper extends BaseMapper<CpCrawlerLog> {
}
