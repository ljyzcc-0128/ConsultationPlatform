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
 * 本 Mapper 服务抽取管道：按「企业 × 产品名」判幂等（同一产品不重复入库）。
 */
@Mapper
public interface ProductSpecMapper extends BaseMapper<CpProductSpec> {

    /** 指定企业下同名产品已存在条数（>0 视为已建档，幂等跳过） */
    @Select("SELECT COUNT(*) FROM cp_product_spec WHERE competitor_id = #{competitorId} AND product_name = #{productName}")
    int countByCompanyAndName(@Param("competitorId") long competitorId, @Param("productName") String productName);
}
