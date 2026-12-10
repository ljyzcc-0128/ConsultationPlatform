package com.example.ums.supplychain.web;

import com.example.ums.supplychain.dto.IndicatorSeriesDto;
import com.example.ums.supplychain.dto.InventoryBlockDto;
import com.example.ums.supplychain.dto.MarketCommentaryDto;
import com.example.ums.supplychain.dto.SupplierUpdateDto;
import com.example.ums.supplychain.dto.TradeRecordDto;
import com.example.ums.supplychain.service.SupplyChainService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import lombok.RequiredArgsConstructor;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * 供应链看板接口（SC-001 ~ SC-004）。
 * 需登录认证（SecurityConfig: /api/v1/supply-chain/** authenticated）。
 */
@RestController
@RequestMapping("/api/v1/supply-chain")
@RequiredArgsConstructor
public class SupplyChainController {

    private final SupplyChainService supplyChainService;

    /** SC-001：原材料市场指标。 */
    @GetMapping("/materials")
    public Map<String, Object> materials() {
        List<IndicatorSeriesDto> indicators = supplyChainService.listMaterials();
        return Map.of("indicators", indicators);
    }

    /** SC-001：指定序列行情点评（影响价格关键因素 + 趋势预判），date 缺省取最新一条，无数据返回空体。 */
    @GetMapping("/commentary")
    public MarketCommentaryDto commentary(
            @RequestParam("seriesCode") String seriesCode,
            @RequestParam(value = "date", required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return supplyChainService.getLatestCommentary(seriesCode, date);
    }

    /** SC-002：供需与库存（组合图）。 */
    @GetMapping("/inventory")
    public InventoryBlockDto inventory() {
        return supplyChainService.getInventory();
    }

    /** SC-003：贸易与物流（可按状态/关键字筛选）。 */
    @GetMapping("/trade-logistics")
    public Map<String, Object> tradeLogistics(
            @RequestParam(required = false) String status,
            @RequestParam(name = "q", required = false) String q) {
        List<TradeRecordDto> records = supplyChainService.listTradeLogistics(status, q);
        return Map.of("records", records);
    }

    /** SC-004：供应商动态。 */
    @GetMapping("/suppliers")
    public Map<String, Object> suppliers() {
        List<SupplierUpdateDto> updates = supplyChainService.listSupplierUpdates();
        return Map.of("updates", updates);
    }
}
