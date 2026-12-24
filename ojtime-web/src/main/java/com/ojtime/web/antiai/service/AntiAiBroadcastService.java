package com.ojtime.web.antiai.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.ojtime.web.antiai.dto.AntiAiBroadcastPageVO;
import com.ojtime.web.antiai.dto.AntiAiBroadcastVO;
import com.ojtime.web.antiai.entity.AntiAiBroadcast;
import com.ojtime.web.antiai.entity.AntiAiViolation;
import com.ojtime.web.antiai.mapper.AntiAiBroadcastMapper;
import com.ojtime.web.audit.Audit;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.common.ResourceNotFoundException;
import com.ojtime.web.forcenotice.ForceNoticeService;
import com.ojtime.web.forcenotice.dto.ForceNoticeCreateRequest;
import com.ojtime.web.record.entity.User;
import com.ojtime.web.record.mapper.UserMapper;
import com.ojtime.web.setting.SystemSettingService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * AI 作弊 · L3 全班通报前的班主任确认。
 *
 * <p>流程：学生命中升级到 L3 时，不直接全班通报，而是建一条 {@code anti_ai_broadcast}
 * 待确认行（每个班级一条），并发强制通知告知班主任：要不要通报、要不要点名。
 * 班主任在「AI 通报确认」页决定后，才真正发全班强制通知；没处理则到期自动作废（不通报）。</p>
 */
@Service
public class AntiAiBroadcastService {

    private static final Logger log = LoggerFactory.getLogger(AntiAiBroadcastService.class);

    public static final String ST_PENDING = "PENDING";
    public static final String ST_SENT = "SENT";
    public static final String ST_DECLINED = "DECLINED";
    public static final String ST_EXPIRED = "EXPIRED";

    /** 同一学生 + 同一班级 24 小时内已有待确认时，不重复建行也不重复打扰老师。 */
    private static final int DEDUPE_HOURS = 24;

    private final AntiAiBroadcastMapper broadcastMapper;
    private final ForceNoticeService forceNotices;
    private final UserMapper userMapper;
    private final SystemSettingService settingService;
    private final JdbcTemplate jdbcTemplate;

    public AntiAiBroadcastService(AntiAiBroadcastMapper broadcastMapper,
                                 ForceNoticeService forceNotices,
                                 UserMapper userMapper,
                                 SystemSettingService settingService,
                                 JdbcTemplate jdbcTemplate) {
        this.broadcastMapper = broadcastMapper;
        this.forceNotices = forceNotices;
        this.userMapper = userMapper;
        this.settingService = settingService;
        this.jdbcTemplate = jdbcTemplate;
    }

    // ------------------------------------------------------------------
    // 写：由升级阶梯调用，询问班主任
    // ------------------------------------------------------------------

    /**
     * 为一次 L3 命中向各班主任发“拟全班通报，请确认”的问询。
     *
     * @param violation        刚写入的违规记录（需要有 id / userId / escalationLevel）
     * @param clazzIds         学生所在班级 id
     * @param studentUsername  学生账号（写进给老师的通知里）
     */
    @Transactional
    public void requestApproval(AntiAiViolation violation, List<Long> clazzIds, String studentUsername) {
        if (violation == null || clazzIds == null || clazzIds.isEmpty()) {
            return;
        }
        OffsetDateTime now = OffsetDateTime.now();
        int expireDays = expireDays();
        for (Long clazzId : clazzIds) {
            Long teacherId = clazzOwnerOf(clazzId);
            if (teacherId == null || teacherId <= 0) {
                continue;
            }
            long pending = broadcastMapper.selectCount(new LambdaQueryWrapper<AntiAiBroadcast>()
                    .eq(AntiAiBroadcast::getUserId, violation.getUserId())
                    .eq(AntiAiBroadcast::getClazzId, clazzId)
                    .eq(AntiAiBroadcast::getStatus, ST_PENDING)
                    .ge(AntiAiBroadcast::getCreatedAt, now.minusHours(DEDUPE_HOURS)));
            if (pending > 0) {
                continue;
            }
            AntiAiBroadcast row = new AntiAiBroadcast();
            row.setViolationId(violation.getId());
            row.setUserId(violation.getUserId());
            row.setClazzId(clazzId);
            row.setTeacherId(teacherId);
            row.setStatus(ST_PENDING);
            row.setCreatedAt(now);
            row.setExpiresAt(now.plusDays(expireDays));
            broadcastMapper.insert(row);

            ForceNoticeCreateRequest notice = new ForceNoticeCreateRequest();
            notice.setTitle("AI 作弊通报待确认");
            notice.setContent("贵班学生 " + studentUsername + " 连续多次提交疑似由 AI 生成的代码（已升级至 L"
                    + (violation.getEscalationLevel() == null ? 3 : violation.getEscalationLevel()) + "）。"
                    + "系统拟面向全班通报，是否需要通报、是否显示该学生姓名，请到「AI 通报确认」页确认；"
                    + "超过 " + expireDays + " 天未确认则视为不通报。");
            notice.setTargetType("user");
            notice.setTargetIds(List.of(teacherId));
            notice.setLevel("normal");
            forceNotices.createAsSystem(notice, null);
        }
    }

    // ------------------------------------------------------------------
    // 写：班主任决定
    // ------------------------------------------------------------------

    /**
     * 班主任（或管理员）确认某条待确认通报。
     *
     * @param id          anti_ai_broadcast.id
     * @param cu          当前登录用户
     * @param broadcast   true = 通报全班；false = 不通报
     * @param showName    仅 broadcast=true 时生效：是否点名
     */
    @Audit(action = "antiai.broadcast.decide", targetType = "anti_ai_broadcast", idArg = 0)
    @Transactional
    public void decide(Long id, CurrentUser cu, boolean broadcast, boolean showName) {
        AntiAiBroadcast row = broadcastMapper.selectOne(new LambdaQueryWrapper<AntiAiBroadcast>()
                .eq(AntiAiBroadcast::getId, id).last("FOR UPDATE"));
        if (row == null) {
            throw new ResourceNotFoundException("通报确认记录不存在: id=" + id);
        }
        boolean admin = PermissionService.hasAny(cu, PermKeys.IDENTITY_ADMIN,
                PermKeys.ANTI_AI_VIEW, PermKeys.ANTI_AI_REVOKE);
        if (!admin && !Objects.equals(row.getTeacherId(), cu == null ? null : cu.id())) {
            throw new AccessDeniedException("只能处理本人班级的通报确认");
        }
        if (!ST_PENDING.equals(row.getStatus())) {
            throw new IllegalArgumentException("这条通报确认已经处理过了");
        }
        OffsetDateTime now = OffsetDateTime.now();
        if (row.getExpiresAt() != null && row.getExpiresAt().isBefore(now)) {
            broadcastMapper.update(null, new LambdaUpdateWrapper<AntiAiBroadcast>()
                    .eq(AntiAiBroadcast::getId, id)
                    .set(AntiAiBroadcast::getStatus, ST_EXPIRED));
            throw new IllegalArgumentException("这条确认已超期作废（未通报）");
        }

        row.setDecidedBy(cu == null ? null : cu.id());
        row.setDecidedAt(now);
        if (broadcast) {
            sendClassNotice(row, showName, usernameOf(row.getUserId()));
            row.setStatus(ST_SENT);
            row.setShowName(showName);
        } else {
            row.setStatus(ST_DECLINED);
            row.setShowName(null);
        }
        broadcastMapper.updateById(row);
        log.info("AI 作弊全班通报确认：broadcast={} showName={} id={} clazz={} by={}",
                broadcast, showName, id, row.getClazzId(), row.getDecidedBy());
    }

    /** 到期未处理的待确认 → EXPIRED（不通报）。定时任务与查询路径均会调用，幂等。 */
    @Transactional
    public int expireDue() {
        return broadcastMapper.update(null, new LambdaUpdateWrapper<AntiAiBroadcast>()
                .eq(AntiAiBroadcast::getStatus, ST_PENDING)
                .lt(AntiAiBroadcast::getExpiresAt, OffsetDateTime.now())
                .set(AntiAiBroadcast::getStatus, ST_EXPIRED));
    }

    // ------------------------------------------------------------------
    // 读：列表（班主任看本人班级 / 管理员看全部）
    // ------------------------------------------------------------------

    public AntiAiBroadcastPageVO list(CurrentUser cu, long page, long size, String status) {
        boolean admin = PermissionService.hasAny(cu, PermKeys.IDENTITY_ADMIN, PermKeys.ANTI_AI_VIEW);
        if (!admin && !PermissionService.has(cu, PermKeys.ANTI_AI_BROADCAST)) {
            throw new AccessDeniedException("无权查看 AI 作弊通报确认");
        }
        expireDue();

        long p = Math.max(1, page);
        long s = Math.min(Math.max(1, size), 100);

        LambdaQueryWrapper<AntiAiBroadcast> qw = new LambdaQueryWrapper<>();
        if (!admin) {
            qw.eq(AntiAiBroadcast::getTeacherId, cu.id());
        }
        if (status != null && !status.isBlank() && !"all".equalsIgnoreCase(status)) {
            qw.eq(AntiAiBroadcast::getStatus, status.trim().toUpperCase());
        }
        qw.orderByDesc(AntiAiBroadcast::getId);

        Page<AntiAiBroadcast> result = broadcastMapper.selectPage(new Page<>(p, s), qw);

        AntiAiBroadcastPageVO vo = new AntiAiBroadcastPageVO();
        vo.setTotal(result.getTotal());
        vo.setPage(result.getCurrent());
        vo.setSize(result.getSize());
        List<AntiAiBroadcast> rows = result.getRecords();
        if (rows.isEmpty()) {
            return vo;
        }

        List<Long> userIds = rows.stream().map(AntiAiBroadcast::getUserId)
                .filter(Objects::nonNull).distinct().toList();
        List<Long> clazzIds = rows.stream().map(AntiAiBroadcast::getClazzId)
                .filter(Objects::nonNull).distinct().toList();
        Map<Long, User> userMap = userIds.isEmpty() ? new HashMap<>()
                : userMapper.selectBatchIds(userIds).stream()
                        .collect(java.util.stream.Collectors.toMap(User::getId, u -> u));
        Map<Long, String> clazzNames = clazzNames(clazzIds);

        for (AntiAiBroadcast r : rows) {
            AntiAiBroadcastVO item = new AntiAiBroadcastVO();
            item.setId(r.getId());
            item.setViolationId(r.getViolationId());
            item.setUserId(r.getUserId());
            User u = userMap.get(r.getUserId());
            if (u != null) {
                item.setUsername(u.getUsername());
                item.setRealname(u.getRealname());
            }
            item.setClazzId(r.getClazzId());
            item.setClazzName(clazzNames.get(r.getClazzId()));
            item.setTeacherId(r.getTeacherId());
            User t = userMap.get(r.getTeacherId());
            if (t != null) {
                item.setTeacherUsername(t.getUsername());
            }
            item.setStatus(r.getStatus());
            item.setShowName(r.getShowName());
            item.setDecidedBy(r.getDecidedBy());
            User d = userMap.get(r.getDecidedBy());
            if (d != null) {
                item.setDecidedByUsername(d.getUsername());
            }
            item.setDecidedAt(r.getDecidedAt());
            item.setCreatedAt(r.getCreatedAt());
            item.setExpiresAt(r.getExpiresAt());
            vo.getItems().add(item);
        }
        return vo;
    }

    // ------------------------------------------------------------------
    // 内部工具
    // ------------------------------------------------------------------

    private void sendClassNotice(AntiAiBroadcast row, boolean showName, String username) {
        ForceNoticeCreateRequest c = new ForceNoticeCreateRequest();
        c.setTitle("AI 作弊通报");
        c.setContent(showName
                ? "本班学生 " + username + " 因连续多次提交疑似由 AI 生成的代码，已被平台检测并按规则升级处理。"
                        + "请同学们独立完成作业，诚信应考。"
                : "本班有同学因连续多次提交疑似由 AI 生成的代码，已被平台检测并按规则升级处理。"
                        + "请同学们独立完成作业，诚信应考。");
        c.setTargetType("clazz");
        c.setTargetIds(List.of(row.getClazzId()));
        c.setLevel("urgent");
        forceNotices.createAsSystem(c, null);
    }

    private String usernameOf(Long userId) {
        User u = userMapper.selectById(userId);
        return (u != null && u.getUsername() != null && !u.getUsername().isBlank())
                ? u.getUsername() : ("#" + userId);
    }

    private Long clazzOwnerOf(Long clazzId) {
        if (jdbcTemplate == null || clazzId == null) {
            return null;
        }
        try {
            List<Long> ids = jdbcTemplate.queryForList(
                    "SELECT owner_id FROM clazz WHERE id = ? AND NOT deleted", Long.class, clazzId);
            return ids.isEmpty() ? null : ids.get(0);
        } catch (Exception e) {
            log.warn("查询班主任失败：clazz={} err={}", clazzId, e.toString());
            return null;
        }
    }

    private Map<Long, String> clazzNames(List<Long> clazzIds) {
        Map<Long, String> out = new HashMap<>();
        if (jdbcTemplate == null || clazzIds.isEmpty()) {
            return out;
        }
        String marks = String.join(",", clazzIds.stream().map(x -> "?").toList());
        try {
            jdbcTemplate.query("SELECT id, name FROM clazz WHERE id IN (" + marks + ")",
                    rs -> {
                        out.put(rs.getLong("id"), rs.getString("name"));
                    }, clazzIds.toArray());
        } catch (Exception e) {
            log.warn("查询班级名称失败：clazz={} err={}", clazzIds, e.toString());
        }
        return out;
    }

    /** 待确认有效期（天），默认 14。 */
    private int expireDays() {
        try {
            String raw = settingService.getRaw("antiai.escalation.broadcastExpireDays");
            if (raw == null || raw.isBlank()) {
                return 14;
            }
            return Math.min(Math.max(1, Integer.parseInt(raw.trim())), 365);
        } catch (Exception e) {
            return 14;
        }
    }

    /** 供管理后台展示：某班待确认数量（未使用时可忽略）。 */
    public List<Long> pendingClazzIds(Long teacherId) {
        List<AntiAiBroadcast> rows = broadcastMapper.selectList(new LambdaQueryWrapper<AntiAiBroadcast>()
                .eq(AntiAiBroadcast::getTeacherId, teacherId)
                .eq(AntiAiBroadcast::getStatus, ST_PENDING));
        List<Long> ids = new ArrayList<>();
        for (AntiAiBroadcast r : rows) {
            ids.add(r.getClazzId());
        }
        return ids;
    }
}
