package com.example.ums.push.jingcai;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.ums.user.mapper.UserMapper;
import com.example.ums.user.model.CpUser;
import org.springframework.stereotype.Component;
import lombok.RequiredArgsConstructor;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/**
 * 晶彩日报接收人解析器。
 *
 * <p>名单来源（去重合并）：
 * <ol>
 *   <li>自动名单：cp_user 中 provider=IAM 且 ACTIVE 的用户，其 external_id 即
 *       IAM uid（工号）= 钉钉 userid。用户 SSO 登录时由 IamUserStore 落库，
 *       因此「登录即自动加入接收名单」，无需手工维护；</li>
 *   <li>手动名单：环境变量 UMS_JINGCAI_RECEIVERS 配置的额外钉钉 userid
 *       （用于覆盖未登录但需要接收的人，如本地账号）。</li>
 * </ol>
 *
 * <p>自动名单可通过 ums.jingcai.auto-subscribe / UMS_JINGCAI_AUTO_SUBSCRIBE=false 关闭。
 *
 * <p>部门分组（部门推送）：登录时落库的 department_name（IAM ORG_NAME）匹配
 * 市场部 / 产品部 / 供应链三组，各组独立推送对应内容的卡片。
 */
@Component
@RequiredArgsConstructor
public class JingcaiReceiverResolver {

    private final JingcaiProperties props;
    private final UserMapper userMapper;

    /** 部门推送分组（按推送内容划分）：市场部 → 资讯每日精选；产品部 → 资讯每日精选；供应链 → 供应链日报 */
    public static final String DEPT_MARKETING = "市场部";
    public static final String DEPT_PRODUCT = "产品部";
    public static final String DEPT_SUPPLY_CHAIN = "供应链";

    /** 解析本次推送的接收人钉钉 userid 列表（手动名单在前，自动名单随后，去重保序）。 */
    public List<String> resolve() {
        LinkedHashSet<String> ids = new LinkedHashSet<>(props.receiverList());
        if (props.isAutoSubscribe()) {
            LambdaQueryWrapper<CpUser> qw = new LambdaQueryWrapper<>();
            qw.eq(CpUser::getProvider, "IAM")
              .eq(CpUser::getStatus, "ACTIVE");
            for (CpUser user : userMapper.selectList(qw)) {
                String externalId = user.getExternalId();
                if (externalId != null && !externalId.isBlank()) {
                    ids.add(externalId.trim());
                }
            }
        }
        return new ArrayList<>(ids);
    }

    /**
     * 按部门分组解析接收人（部门定向推送）：department_name（IAM ORG_NAME，含组织路径
     * ORG_NAME_PATH 场景按包含匹配）归入市场部 / 产品部 / 供应链三组；未匹配部门、
     * 部门未补全的用户不进入任何组（不推送部门定向卡片）。
     *
     * @return 组名 → 钉钉 userid 列表（固定三组顺序，空组也保留占位，便于调用方报告）
     */
    public Map<String, List<String>> resolveGroupedByDepartment() {
        Map<String, List<String>> groups = new LinkedHashMap<>();
        groups.put(DEPT_MARKETING, new ArrayList<>());
        groups.put(DEPT_PRODUCT, new ArrayList<>());
        groups.put(DEPT_SUPPLY_CHAIN, new ArrayList<>());
        if (!props.isAutoSubscribe()) {
            return groups;
        }
        LambdaQueryWrapper<CpUser> qw = new LambdaQueryWrapper<>();
        qw.eq(CpUser::getProvider, "IAM")
          .eq(CpUser::getStatus, "ACTIVE");
        for (CpUser user : userMapper.selectList(qw)) {
            String externalId = user.getExternalId();
            String deptName = user.getDepartmentName();
            if (externalId == null || externalId.isBlank() || deptName == null || deptName.isBlank()) {
                continue;
            }
            String group = matchDepartment(deptName);
            if (group != null) {
                List<String> ids = groups.get(group);
                if (!ids.contains(externalId.trim())) {
                    ids.add(externalId.trim());
                }
            }
        }
        return groups;
    }

    /**
     * 测试接收人解析（每日精选群推送测试模式）：把配置值解析为钉钉 userid。
     *
     * <p>每个配置值按以下顺序解析：
     * <ol>
     *   <li>cp_user 表匹配（external_id = 工号 = 钉钉userid，或 username = 登录账号），
     *       取匹配行的 external_id；与日报接收人解析同源，SSO 登录过的账号自动可配；</li>
     *   <li>表内无匹配 → 按字面量当作钉钉 userid 使用（覆盖未落库的临时测试号）。</li>
     * </ol>
     */
    public List<String> resolveTestReceivers() {
        List<String> configured = props.groupTestUserIdList();
        if (configured.isEmpty()) {
            return List.of();
        }
        LinkedHashSet<String> ids = new LinkedHashSet<>();
        for (String raw : configured) {
            String v = raw.trim();
            String dingtalkId = null;
            LambdaQueryWrapper<CpUser> qw = new LambdaQueryWrapper<>();
            qw.eq(CpUser::getExternalId, v).or().eq(CpUser::getUsername, v);
            for (CpUser user : userMapper.selectList(qw)) {
                if (user.getExternalId() != null && !user.getExternalId().isBlank()) {
                    dingtalkId = user.getExternalId().trim();
                    break;
                }
            }
            if (dingtalkId == null) {
                logFallback(v);
                dingtalkId = v;
            }
            ids.add(dingtalkId);
        }
        return new ArrayList<>(ids);
    }

    private static void logFallback(String configured) {
        org.slf4j.LoggerFactory.getLogger(JingcaiReceiverResolver.class)
                .warn("测试接收人 {} 未在 cp_user 匹配到（external_id/username），按字面量当作钉钉 userid 使用", configured);
    }

    /** 部门名称匹配推送分组：供应链优先（含"供应链"字样），其后产品部/市场部（包含匹配） */
    private String matchDepartment(String deptName) {
        String name = deptName.trim();
        if (name.contains("供应链") || name.contains("supply") || name.contains("Supply")) {
            return DEPT_SUPPLY_CHAIN;
        }
        if (name.contains("产品") || name.contains("Product") || name.contains("product")) {
            return DEPT_PRODUCT;
        }
        if (name.contains("市场") || name.contains("Market") || name.contains("market")) {
            return DEPT_MARKETING;
        }
        return null;
    }
}
