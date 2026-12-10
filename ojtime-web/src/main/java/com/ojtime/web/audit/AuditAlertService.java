package com.ojtime.web.audit;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ojtime.web.audit.dto.AuditAlertPageVO;
import com.ojtime.web.audit.dto.AuditAlertVO;
import com.ojtime.web.audit.entity.AuditAlert;
import com.ojtime.web.audit.entity.AuditLog;
import com.ojtime.web.audit.mapper.AuditAlertMapper;
import com.ojtime.web.audit.mapper.AuditLogMapper;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.common.ResourceNotFoundException;
import com.ojtime.web.message.entity.Message;
import com.ojtime.web.message.mapper.MessageMapper;
import com.ojtime.web.message.mute.MuteService;
import com.ojtime.web.record.entity.User;
import com.ojtime.web.record.mapper.UserMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Predicate;

/**
 * 审计告警服务（阶段100「便于网站管理」· 审计告警）。
 *
 * <p>规则（扫描 {@code audit_log} 近 {@value #WINDOW_MINUTES} 分钟窗口，按操作人聚合）：</p>
 * <ul>
 *   <li>{@link #RULE_MASS_DELETE}「批量删除」：动作含 {@code delete}（不含 {@code pm.} 前缀）> {@value #THRESHOLD_DELETE}</li>
 *   <li>{@link #RULE_MASS_ROLE}「批量权限 / 角色变更」：{@code user.roles.*} / {@code role.*} > {@value #THRESHOLD_ROLE}</li>
 *   <li>{@link #RULE_MASS_MUTE}「批量禁言 / 私信删除」：{@code mute.*} / {@code pm.delete} > {@value #THRESHOLD_MUTE}</li>
 * </ul>
 *
 * <p>去重：同「规则 + 操作人 + 窗口」只落一条（窗口按 10 分钟对齐，DB 侧另有唯一索引兜底）。
 * 命中后给站点所有者/系统账号（{@code users.is_owner=true} 或 {@code users.is_system=true}，
 * 阶段194）发系统私信（发件人 admin id=1=系统账号，<b>无站内通知模块</b>）。</p>
 *
 * <p>查询 / 处理接口权限沿用既有 {@link PermKeys#SYSTEM_AUDIT}（管理员专属）。</p>
 */
@Service
public class AuditAlertService {

    private static final Logger log = LoggerFactory.getLogger(AuditAlertService.class);

    /** 统计窗口（分钟）；与 {@code AuditAlertJob} 的调度间隔一致。 */
    public static final int WINDOW_MINUTES = 10;

    /** 规则：批量删除。 */
    public static final String RULE_MASS_DELETE = "mass.delete";
    /** 规则：批量权限 / 角色变更。 */
    public static final String RULE_MASS_ROLE = "mass.role";
    /** 规则：批量禁言 / 私信删除。 */
    public static final String RULE_MASS_MUTE = "mass.mute";

    /** 阈值：批量删除。 */
    public static final int THRESHOLD_DELETE = 20;
    /** 阈值：批量权限 / 角色变更。 */
    public static final int THRESHOLD_ROLE = 10;
    /** 阈值：批量禁言 / 私信删除。 */
    public static final int THRESHOLD_MUTE = 20;

    /** 分页单页上限。 */
    private static final int MAX_PAGE_SIZE = 200;

    private final AuditLogMapper auditLogMapper;
    private final AuditAlertMapper alertMapper;
    private final UserMapper userMapper;
    private final MessageMapper messageMapper;
    private final ObjectMapper objectMapper;

    public AuditAlertService(AuditLogMapper auditLogMapper,
                             AuditAlertMapper alertMapper,
                             UserMapper userMapper,
                             MessageMapper messageMapper,
                             ObjectMapper objectMapper) {
        this.auditLogMapper = auditLogMapper;
        this.alertMapper = alertMapper;
        this.userMapper = userMapper;
        this.messageMapper = messageMapper;
        this.objectMapper = objectMapper;
    }

    // ------------------------------------------------------------------
    // 规则定义
    // ------------------------------------------------------------------

    /** 一条告警规则。 */
    private static final class Rule {
        final String key;
        final String label;
        final int threshold;
        final Predicate<String> matcher;

        Rule(String key, String label, int threshold, Predicate<String> matcher) {
            this.key = key;
            this.label = label;
            this.threshold = threshold;
            this.matcher = matcher;
        }
    }

    private static final List<Rule> RULES = List.of(
            new Rule(RULE_MASS_DELETE, "批量删除", THRESHOLD_DELETE, AuditAlertService::isDeleteAction),
            new Rule(RULE_MASS_ROLE, "批量权限 / 角色变更", THRESHOLD_ROLE, AuditAlertService::isRoleAction),
            new Rule(RULE_MASS_MUTE, "批量禁言 / 私信删除", THRESHOLD_MUTE, AuditAlertService::isMuteOrPmDeleteAction));

    /** 删除类动作：含 {@code delete}，但排除 {@code pm.} 前缀（私信删除归「禁言 / 私信」规则）。 */
    static boolean isDeleteAction(String action) {
        if (action == null) {
            return false;
        }
        String a = action.toLowerCase();
        return a.contains("delete") && !a.startsWith("pm.");
    }

    /** 权限 / 角色变更：{@code user.roles.*} 或 {@code role.*}。 */
    static boolean isRoleAction(String action) {
        if (action == null) {
            return false;
        }
        return action.startsWith("user.roles.") || action.startsWith("role.");
    }

    /** 禁言 / 私信删除：{@code mute.*} 或 {@code pm.delete}。 */
    static boolean isMuteOrPmDeleteAction(String action) {
        if (action == null) {
            return false;
        }
        return action.startsWith("mute.") || "pm.delete".equals(action);
    }

    /**
     * 当前 10 分钟窗口起点（按小时内的分钟对齐，如 03:00 / 03:10 / …）。
     */
    static OffsetDateTime currentWindowStart(OffsetDateTime now, int windowMinutes) {
        int w = windowMinutes <= 0 ? WINDOW_MINUTES : windowMinutes;
        OffsetDateTime base = now.truncatedTo(ChronoUnit.HOURS);
        int mins = (now.getMinute() / w) * w;
        return base.plusMinutes(mins);
    }

    // ------------------------------------------------------------------
    // 扫描（定时任务调用）
    // ------------------------------------------------------------------

    /**
     * 扫描近窗口审计日志，命中规则则落告警 + 通知所有者。
     *
     * @return 本次新生成的告警条数
     */
    @Transactional
    public int scan() {
        OffsetDateTime now = OffsetDateTime.now();
        OffsetDateTime since = now.minusMinutes(WINDOW_MINUTES);
        OffsetDateTime windowStart = currentWindowStart(now, WINDOW_MINUTES);
        OffsetDateTime windowEnd = windowStart.plusMinutes(WINDOW_MINUTES);

        List<AuditLog> rows = auditLogMapper.selectList(new LambdaQueryWrapper<AuditLog>()
                .ge(AuditLog::getCreatedAt, since)
                .isNotNull(AuditLog::getActorId)
                .orderByAsc(AuditLog::getId));

        // 豁免名单：站点所有者(is_owner)与系统账号(is_system)的任何操作都不触发告警
        Set<Long> exemptActorIds = new HashSet<>();
        for (User u : userMapper.selectList(new LambdaQueryWrapper<User>()
                .and(w -> w.eq(User::getIsOwner, true).or().eq(User::getIsSystem, true)))) {
            if (u != null && u.getId() != null) {
                exemptActorIds.add(u.getId());
            }
        }

        Map<String, Acc> accs = new LinkedHashMap<>();
        for (AuditLog row : rows) {
            if (row == null || row.getActorId() == null || row.getAction() == null) {
                continue;
            }
            if (exemptActorIds.contains(row.getActorId())) {
                continue;
            }
            for (Rule rule : RULES) {
                if (rule.matcher.test(row.getAction())) {
                    String key = row.getActorId() + "|" + rule.key;
                    Acc acc = accs.computeIfAbsent(key,
                            k -> new Acc(rule, row.getActorId(), row.getActorName()));
                    acc.total++;
                    acc.actions.merge(row.getAction(), 1, Integer::sum);
                }
            }
        }

        int created = 0;
        for (Acc acc : accs.values()) {
            if (acc.total <= acc.rule.threshold) {
                continue;
            }
            long existing = alertMapper.selectCount(new LambdaQueryWrapper<AuditAlert>()
                    .eq(AuditAlert::getRule, acc.rule.key)
                    .eq(AuditAlert::getActorId, acc.actorId)
                    .eq(AuditAlert::getWindowStart, windowStart));
            if (existing > 0) {
                continue;
            }
            AuditAlert alert = new AuditAlert();
            alert.setRule(acc.rule.key);
            alert.setRuleLabel(acc.rule.label);
            alert.setActorId(acc.actorId);
            alert.setActorName(acc.actorName);
            alert.setAlarmCount(acc.total);
            alert.setThreshold(acc.rule.threshold);
            alert.setWindowStart(windowStart);
            alert.setWindowEnd(windowEnd);
            alert.setDetail(buildDetail(acc));
            alert.setAckStatus(0);
            alert.setCreatedAt(now);
            alertMapper.insert(alert);
            notifyOwners(alert);
            created++;
        }
        if (created > 0) {
            log.warn("审计告警：本窗口新生成 {} 条", created);
        }
        return created;
    }

    // ------------------------------------------------------------------
    // 查询 / 处理
    // ------------------------------------------------------------------

    /** 分页列出告警（按 id 倒序）。{@code acknowledged} 为空 = 不过滤。 */
    public AuditAlertPageVO list(long page, long size, Boolean acknowledged) {
        PermissionService.require(PermKeys.SYSTEM_AUDIT, "无权限查看审计告警");
        long p = Math.max(1, page);
        long s = Math.min(Math.max(1, size), MAX_PAGE_SIZE);

        LambdaQueryWrapper<AuditAlert> qw = new LambdaQueryWrapper<>();
        if (acknowledged != null) {
            qw.eq(AuditAlert::getAckStatus, acknowledged ? 1 : 0);
        }
        qw.orderByDesc(AuditAlert::getId);

        Page<AuditAlert> result = alertMapper.selectPage(new Page<>(p, s), qw);
        AuditAlertPageVO vo = new AuditAlertPageVO();
        vo.setTotal(result.getTotal());
        vo.setPage(result.getCurrent());
        vo.setSize(result.getSize());
        for (AuditAlert a : result.getRecords()) {
            vo.getItems().add(toVO(a));
        }
        return vo;
    }

    /** 标记告警已处理。 */
    @Audit(action = "audit.alert.ack", targetType = "audit_alert", idArg = 0)
    @Transactional
    public void ack(Long id) {
        CurrentUser cu = PermissionService.require(PermKeys.SYSTEM_AUDIT, "无权限处理审计告警");
        AuditAlert a = alertMapper.selectById(id);
        if (a == null) {
            throw new ResourceNotFoundException("告警不存在: id=" + id);
        }
        if (Integer.valueOf(1).equals(a.getAckStatus())) {
            return; // 幂等
        }
        alertMapper.update(null, new LambdaUpdateWrapper<AuditAlert>()
                .eq(AuditAlert::getId, id)
                .set(AuditAlert::getAckStatus, 1)
                .set(AuditAlert::getAckBy, cu.id())
                .set(AuditAlert::getAckAt, OffsetDateTime.now()));
    }

    // ------------------------------------------------------------------
    // 内部
    // ------------------------------------------------------------------

    /**
     * 给站点所有者/系统账号发系统私信（发件人 = admin id=1，阶段194 语义为「系统账号」；
     * 无站内通知模块）。
     *
     * <p>阶段194：admin 不再是 owner，而是 system 账号；为<b>不回归</b>（admin 原本也收告警），
     * 收件人取「站点所有者 或 系统账号」。</p>
     */
    private void notifyOwners(AuditAlert alert) {
        List<User> owners;
        try {
            owners = userMapper.selectList(new LambdaQueryWrapper<User>()
                    .and(w -> w.eq(User::getIsOwner, true).or().eq(User::getIsSystem, true)));
        } catch (Exception e) {
            log.warn("查询站点所有者失败，跳过审计告警通知: {}", e.toString());
            return;
        }
        if (owners == null || owners.isEmpty()) {
            return;
        }
        String content = buildNotice(alert);
        for (User o : owners) {
            if (o == null || o.getId() == null) {
                continue;
            }
            try {
                Message m = new Message();
                m.setFromId(MuteService.SYSTEM_USER_ID);
                m.setToId(o.getId());
                m.setContent(content);
                messageMapper.insert(m);
            } catch (Exception e) {
                log.warn("发送审计告警私信失败: to={} err={}", o.getId(), e.toString());
            }
        }
    }

    private String buildNotice(AuditAlert a) {
        return "【审计告警】账号「" + (a.getActorName() == null ? a.getActorId() : a.getActorName())
                + "」在最近 " + WINDOW_MINUTES + " 分钟内触发规则「" + a.getRuleLabel()
                + "」（命中 " + a.getAlarmCount() + " 次，阈值 " + a.getThreshold()
                + "）。请前往「审计告警」页面查看并处理。";
    }

    /** 详情 JSON：规则 + 命中动作明细。 */
    private String buildDetail(Acc acc) {
        try {
            ObjectNode root = objectMapper.createObjectNode();
            root.put("rule", acc.rule.key);
            root.put("ruleLabel", acc.rule.label);
            root.put("threshold", acc.rule.threshold);
            root.put("alarmCount", acc.total);
            ArrayNode items = root.putArray("actions");
            for (Map.Entry<String, Integer> e : acc.actions.entrySet()) {
                ObjectNode n = items.addObject();
                n.put("action", e.getKey());
                n.put("count", e.getValue());
            }
            return objectMapper.writeValueAsString(root);
        } catch (Exception e) {
            return "{\"alarmCount\":" + acc.total + "}";
        }
    }

    private static AuditAlertVO toVO(AuditAlert a) {
        AuditAlertVO vo = new AuditAlertVO();
        vo.setId(a.getId());
        vo.setRule(a.getRule());
        vo.setRuleLabel(a.getRuleLabel() == null ? a.getRule() : a.getRuleLabel());
        vo.setActorId(a.getActorId());
        vo.setActorName(a.getActorName());
        vo.setAlarmCount(a.getAlarmCount());
        vo.setThreshold(a.getThreshold());
        vo.setWindowStart(a.getWindowStart());
        vo.setWindowEnd(a.getWindowEnd());
        vo.setDetail(a.getDetail());
        vo.setAcknowledged(Integer.valueOf(1).equals(a.getAckStatus()));
        vo.setAckBy(a.getAckBy());
        vo.setAckAt(a.getAckAt());
        vo.setCreatedAt(a.getCreatedAt());
        return vo;
    }

    /** 聚合累加器。 */
    private static final class Acc {
        final Rule rule;
        final Long actorId;
        final String actorName;
        int total = 0;
        final Map<String, Integer> actions = new TreeMap<>();

        Acc(Rule rule, Long actorId, String actorName) {
            this.rule = rule;
            this.actorId = actorId;
            this.actorName = actorName;
        }
    }
}
