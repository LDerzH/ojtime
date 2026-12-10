package com.ojtime.web.audit;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.ojtime.web.audit.dto.AuditActionVO;
import com.ojtime.web.audit.dto.AuditLogPageVO;
import com.ojtime.web.audit.dto.AuditLogVO;
import com.ojtime.web.audit.entity.AuditLog;
import com.ojtime.web.audit.mapper.AuditLogMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 审计日志服务（阶段57）：写入 / 查询 / 过期清理。
 *
 * <p>写入入口 {@link #record(AuditLog)} 用 {@code REQUIRES_NEW} 独立事务：
 * 即便业务事务回滚（操作失败），审计留痕仍会落库。</p>
 */
@Service
public class AuditService {

    private static final Logger log = LoggerFactory.getLogger(AuditService.class);

    /** 详情文本最大长度（防御，DB 列为 text 但避免无限膨胀）。 */
    private static final int MAX_DETAIL_LEN = 20000;

    /** 分页单页上限。 */
    private static final int MAX_PAGE_SIZE = 200;

    private final AuditLogMapper auditLogMapper;

    /** 目标引用批量解析（阶段91：用户名 / 实名 / 题目 pid，供显示名与跳转路由）。 */
    private final AuditRefResolver refResolver;

    public AuditService(AuditLogMapper auditLogMapper, AuditRefResolver refResolver) {
        this.auditLogMapper = auditLogMapper;
        this.refResolver = refResolver;
    }

    // ------------------------------------------------------------------
    // 写入
    // ------------------------------------------------------------------

    /**
     * 落一条审计日志（独立事务，失败抛出由调用方决定是否吞掉）。
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void record(AuditLog entry) {
        if (entry == null || entry.getAction() == null) {
            return;
        }
        if (entry.getCreatedAt() == null) {
            entry.setCreatedAt(OffsetDateTime.now());
        }
        if (entry.getSuccess() == null) {
            entry.setSuccess(true);
        }
        String detail = entry.getDetail();
        if (detail != null && detail.length() > MAX_DETAIL_LEN) {
            entry.setDetail(detail.substring(0, MAX_DETAIL_LEN) + "…(truncated)");
        }
        entry.setActorName(cap(entry.getActorName(), 64));
        entry.setAction(cap(entry.getAction(), 64));
        entry.setTargetType(cap(entry.getTargetType(), 32));
        entry.setTargetId(cap(entry.getTargetId(), 64));
        entry.setTargetName(cap(entry.getTargetName(), 160));
        entry.setIp(cap(entry.getIp(), 64));
        auditLogMapper.insert(entry);
    }

    // ------------------------------------------------------------------
    // 查询
    // ------------------------------------------------------------------

    /**
     * 分页查询（时间倒序）。
     *
     * @param actorId    操作人筛选（可空）
     * @param action     动作筛选（可空）
     * @param targetType 目标类型筛选（可空）
     * @param from       起始时间（含，可空）
     * @param to         结束时间（含，可空）
     * @param keyword    关键字（模糊匹配 目标名 / 目标 id / 操作人 / 动作，可空）
     */
    public AuditLogPageVO list(Long actorId, String action, String targetType,
                               OffsetDateTime from, OffsetDateTime to, String keyword,
                               long page, long size) {
        long p = Math.max(1, page);
        long s = Math.min(Math.max(1, size), MAX_PAGE_SIZE);

        LambdaQueryWrapper<AuditLog> qw = new LambdaQueryWrapper<>();
        if (actorId != null) {
            qw.eq(AuditLog::getActorId, actorId);
        }
        if (action != null && !action.isBlank()) {
            qw.eq(AuditLog::getAction, action.trim());
        }
        if (targetType != null && !targetType.isBlank()) {
            qw.eq(AuditLog::getTargetType, targetType.trim());
        }
        if (from != null) {
            qw.ge(AuditLog::getCreatedAt, from);
        }
        if (to != null) {
            qw.le(AuditLog::getCreatedAt, to);
        }
        if (keyword != null && !keyword.isBlank()) {
            String kw = keyword.trim();
            qw.and(w -> w.apply("lower(target_name) LIKE lower({0})", "%" + kw + "%")
                    .or().apply("lower(target_id) LIKE lower({0})", "%" + kw + "%")
                    .or().apply("lower(actor_name) LIKE lower({0})", "%" + kw + "%")
                    .or().apply("lower(action) LIKE lower({0})", "%" + kw + "%"));
        }
        qw.orderByDesc(AuditLog::getId);

        Page<AuditLog> result = auditLogMapper.selectPage(new Page<>(p, s), qw);

        List<AuditLog> rows = result.getRecords();
        // 一次性批量解析本页目标引用（避免 N+1）：用户（显示名 / 路由）+ 题目（pid / 路由）。
        Map<String, AuditRefResolver.UserRef> userRefs = refResolver.resolveUsers(collectUserKeys(rows));
        Map<Long, AuditRefResolver.ProblemRef> problemRefs = refResolver.resolveProblems(collectProblemIds(rows));

        AuditLogPageVO vo = new AuditLogPageVO();
        vo.setTotal(result.getTotal());
        vo.setPage(result.getCurrent());
        vo.setSize(result.getSize());
        for (AuditLog e : rows) {
            vo.getItems().add(toVO(e, userRefs, problemRefs));
        }
        return vo;
    }

    /**
     * 可选动作清单：目录里的动作 ∪ 库中已出现过的动作（去重，目录优先保序，其余按 id 补充）。
     */
    public List<AuditActionVO> availableActions() {
        List<AuditActionVO> out = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (var e : AuditActions.catalog().entrySet()) {
            out.add(new AuditActionVO(e.getKey(), e.getValue()));
            seen.add(e.getKey());
        }
        for (String action : distinctActions()) {
            if (action != null && seen.add(action)) {
                out.add(new AuditActionVO(action, AuditActions.labelOf(action)));
            }
        }
        return out;
    }

    /** 库中已出现过的动作标识（去重）。 */
    private List<String> distinctActions() {
        QueryWrapper<AuditLog> qw = new QueryWrapper<>();
        qw.select("DISTINCT action").orderByAsc("action");
        List<AuditLog> rows = auditLogMapper.selectList(qw);
        List<String> out = new ArrayList<>();
        if (rows == null) {
            return out;
        }
        for (AuditLog r : rows) {
            if (r.getAction() != null) {
                out.add(r.getAction());
            }
        }
        return out;
    }

    // ------------------------------------------------------------------
    // 清理
    // ------------------------------------------------------------------

    /**
     * 清理早于 {@code cutoff} 的记录，返回删除条数。
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public int cleanupBefore(OffsetDateTime cutoff) {
        if (cutoff == null) {
            return 0;
        }
        Long deleted = auditLogMapper.selectCount(new LambdaQueryWrapper<AuditLog>()
                .lt(AuditLog::getCreatedAt, cutoff));
        auditLogMapper.delete(new LambdaQueryWrapper<AuditLog>()
                .lt(AuditLog::getCreatedAt, cutoff));
        int n = deleted == null ? 0 : deleted.intValue();
        log.info("审计日志清理完成 cutoff={} deleted={}", cutoff, n);
        return n;
    }

    // ------------------------------------------------------------------
    // 内部
    // ------------------------------------------------------------------

    /** 收集本页里 {@code targetType=user} 的目标 id（可能是用户 id 或用户名）。 */
    private static Set<String> collectUserKeys(List<AuditLog> rows) {
        Set<String> keys = new LinkedHashSet<>();
        for (AuditLog e : rows) {
            if ("user".equals(e.getTargetType()) && e.getTargetId() != null && !e.getTargetId().isBlank()) {
                keys.add(e.getTargetId().trim());
            }
        }
        return keys;
    }

    /** 收集本页里 {@code targetType=problem} 的目标内部 id。 */
    private static Set<Long> collectProblemIds(List<AuditLog> rows) {
        Set<Long> ids = new LinkedHashSet<>();
        for (AuditLog e : rows) {
            if ("problem".equals(e.getTargetType()) && e.getTargetId() != null) {
                try {
                    ids.add(Long.parseLong(e.getTargetId().trim()));
                } catch (NumberFormatException ignored) {
                    // 非数字（如已是 pid）→ 不参与反查
                }
            }
        }
        return ids;
    }

    private static AuditLogVO toVO(AuditLog e,
                                   Map<String, AuditRefResolver.UserRef> userRefs,
                                   Map<Long, AuditRefResolver.ProblemRef> problemRefs) {
        AuditLogVO vo = new AuditLogVO();
        vo.setId(e.getId());
        vo.setActorId(e.getActorId());
        vo.setActorName(e.getActorName());
        vo.setAction(e.getAction());
        vo.setActionLabel(AuditActions.labelOf(e.getAction()));
        vo.setTargetType(e.getTargetType());
        vo.setTargetId(e.getTargetId());
        vo.setTargetName(e.getTargetName());

        AuditRefResolver.UserRef userRef = "user".equals(e.getTargetType()) && e.getTargetId() != null
                ? userRefs.get(e.getTargetId().trim()) : null;
        AuditRefResolver.ProblemRef problemRef = null;
        if ("problem".equals(e.getTargetType()) && e.getTargetId() != null) {
            try {
                problemRef = problemRefs.get(Long.parseLong(e.getTargetId().trim()));
            } catch (NumberFormatException ignored) {
                // 非数字 targetId → 无题目引用
            }
        }

        vo.setTargetDisplayName(userDisplay(userRef));
        vo.setTargetRoute(AuditTargetRoutes.route(e.getTargetType(), e.getTargetId(),
                userRef == null ? null : userRef.id(),
                problemRef == null ? null : problemRef.pid()));
        vo.setSummary(AuditSummary.build(
                e.getAction(),
                !Boolean.FALSE.equals(e.getSuccess()),
                e.getTargetType(),
                e.getTargetId(),
                e.getTargetName(),
                userRef == null ? null : userRef.username(),
                userDisplay(userRef),
                problemRef == null ? null : problemRef.pid(),
                problemRef == null ? null : problemRef.title(),
                e.getDetail()));

        vo.setSuccess(e.getSuccess());
        vo.setDetail(e.getDetail());
        vo.setIp(e.getIp());
        vo.setCreatedAt(e.getCreatedAt());
        return vo;
    }

    /**
     * 用户显示名（阶段91）：有实名 → {@code 用户名（实名）}，否则仅 {@code 用户名}；
     * 未解析到用户 → {@code null}。
     */
    private static String userDisplay(AuditRefResolver.UserRef ref) {
        if (ref == null || ref.username() == null || ref.username().isBlank()) {
            return null;
        }
        String realname = ref.realname();
        if (realname != null && !realname.isBlank()) {
            return ref.username() + "（" + realname + "）";
        }
        return ref.username();
    }

    private static String cap(String s, int max) {
        if (s == null) {
            return null;
        }
        return s.length() <= max ? s : s.substring(0, max);
    }
}
