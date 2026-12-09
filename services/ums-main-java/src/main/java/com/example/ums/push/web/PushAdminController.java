package com.example.ums.push.web;

import com.example.ums.push.dto.PushTaskDto;
import com.example.ums.push.jingcai.DailyDigestGroupPushService;
import com.example.ums.push.jingcai.JingcaiDepartmentPushService;
import com.example.ums.push.service.PushTaskService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import lombok.RequiredArgsConstructor;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 推送任务管理后台接口。 */
@RestController
@RequestMapping("/api/v1/admin/push")
@RequiredArgsConstructor
public class PushAdminController {

    private final PushTaskService pushTaskService;
    private final JingcaiDepartmentPushService departmentPushService;
    private final DailyDigestGroupPushService groupPushService;

    /** 推送任务列表（含统计）。 */
    @GetMapping
    public List<PushTaskDto> list() {
        return pushTaskService.list();
    }

    /** 切换推送任务启停状态（RUNNING ↔ PAUSED）。 */
    @PostMapping("/{id}/toggle")
    public PushTaskDto toggle(@PathVariable String id) {
        return pushTaskService.toggleStatus(id);
    }

    /**
     * 手动触发晶彩卡片部门分组推送：
     * 供应链 → 供应链看板日报；市场部+产品部 → 资讯每日精选（资讯中心/分析中心双按钮）。
     * 用于联调验证与定时任务外的按需推送，返回各组接收人数与钉钉 task_id。
     */
    @PostMapping("/jingcai/digest")
    public Map<String, Object> sendJingcaiDigest() {
        try {
            JingcaiDepartmentPushService.DeptPushReport report = departmentPushService.pushByDepartment();
            Map<String, Object> result = new LinkedHashMap<>();
            Map<String, Integer> groupSizes = new LinkedHashMap<>();
            report.groups().forEach((group, ids) -> groupSizes.put(group, ids.size()));
            result.put("groups", groupSizes);
            result.put("taskIds", report.taskIds());
            if (report.taskIds().isEmpty()) {
                result.put("message", "无任何分组发起推送：各组接收人为空（或部门未补全）、或当日无资讯内容");
            }
            return result;
        } catch (Exception e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        }
    }

    /**
     * 手动触发每日精选群聊互动卡片推送（IM_GROUP 场域，一次性投放到目标群聊）。
     * 用于联调验证卡片渲染、空资讯兜底与按钮跳转；未启用群推送返回提示信息。
     */
    @PostMapping("/jingcai/group-digest")
    public Map<String, Object> sendDailyDigestGroup() {
        Map<String, Object> result = new LinkedHashMap<>();
        try {
            DailyDigestGroupPushService.GroupPushReport report = groupPushService.push();
            if (report == null) {
                result.put("message", "群聊每日精选推送未启用（UMS_JINGCAI_GROUP_PUSH_ENABLED=false 或 UMS_JINGCAI_ENABLED=false）");
                return result;
            }
            result.put("itemCount", report.itemCount());
            result.put("openConversationId", report.openConversationId());
            result.put("cardTemplateId", report.cardTemplateId());
            result.put("processQueryKey", report.processQueryKey());
            return result;
        } catch (Exception e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        }
    }
}
