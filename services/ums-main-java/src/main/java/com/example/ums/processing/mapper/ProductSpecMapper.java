package com.example.ums.processing.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.ums.processing.model.CpProductSpec;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * 竞品产品对标数据访问（BaseMapper 供 AI 抽取管道写入，沿用 mp 通用 CRUD）。
 *
 * <p>页面查询走 {@link CompetitorMapper#selectProductSpecs()}（join 企业名）；
 * 本 Mapper 服务抽取管道：按「企业 × 产品名」查主键，供 upsert 回填缺失字段。
 */
@Mapper
public interface ProductSpecMapper extends BaseMapper<CpProductSpec> {

    /** 指定企业下同名产品主键（不存在返回 null；供抽取管道 upsert 回填缺失字段） */
    @Select("SELECT id FROM cp_product_spec WHERE competitor_id = #{competitorId} AND product_name = #{productName} ORDER BY id LIMIT 1")
    Long selectIdByCompanyAndName(@Param("competitorId") long competitorId, @Param("productName") String productName);
}
