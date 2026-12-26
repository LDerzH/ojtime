package com.ojtime.web.message.mute;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ojtime.web.audit.Audit;
import com.ojtime.web.audit.AuditContext;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.clazz.CampusScope;
import com.ojtime.web.message.entity.Message;
import com.ojtime.web.message.entity.UserMute;
import com.ojtime.web.message.mapper.MessageMapper;
import com.ojtime.web.message.mapper.UserMuteMapper;
import com.ojtime.web.message.mute.dto.MuteBatchResultVO;
import com.ojtime.web.message.mute.dto.MutePageVO;
import com.ojtime.web.message.mute.dto.MuteRowVO;
import com.ojtime.web.message.mute.dto.MuteUserPageVO;
import com.ojtime.web.message.mute.dto.MuteUserRowVO;
import com.ojtime.web.record.entity.User;
import com.ojtime.web.record.mapper.UserMapper;
import com.ojtime.web.role.RolePermissionResolver;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * 禁言服务（阶段99）。
 *
 * <p>权限：禁言需 {@link PermKeys#MUTE_APPLY}、解除需 {@link PermKeys#MUTE_LIFT}
 * （均为管理员专属）。禁止禁言「站点所有者 / 持有 mute.apply 的人」，也禁止禁言自己。</p>
 *
 * <p>数据形态：{@code user_mute} 一行 = 一次禁言；{@code scope} 用 JSON 数组文本存
 * （如 {@code ["post","record","pm"]}，与 {@code role.permissions} 一致）。「生效」=
 * {@code active=true} 且未到期（{@code expires_at} 为空 或 {@code > now()}）。</p>
 *
 * <p>通知：项目当前<b>无</b>站内通知模块，按约定用「系统私信」下发（发件人固定为
 * {@link #SYSTEM_USER_ID}=admin，直达被禁言者会话）。</p>
 */
@Service
public class MuteService {

    private static final Logger log = LoggerFactory.getLogger(MuteService.class);

    /** 系统发件账号（admin）id —— 用于下发站内通知私信。 */
    public static final long SYSTEM_USER_ID = 1L;

    /** 原因长度上限（与 user_mute.reason varchar(500) 对齐）。 */
    public static final int MAX_REASON_LENGTH = 500;

    /** 通知正文里的时间格式。 */
    private static final DateTimeFormatter NOTICE_TIME =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    /**
     * 「当前生效」子查询（供全用户列表按状态过滤）：
     * active 且未到期。列名 / 表名与 schema 一致。
     */
    private static final String ACTIVE_MUTE_SUBQUERY =
            "SELECT user_id FROM user_mute WHERE active = true AND (expires_at IS NULL OR expires_at > now())";

    private final UserMuteMapper muteMapper;
    private final UserMapper userMapper;
    private final MessageMapper messageMapper;
    private final RolePermissionResolver permissionResolver;
    private final ObjectMapper objectMapper;
    private final CampusScope campusScope;

    public MuteService(UserMuteMapper muteMapper,
                       UserMapper userMapper,
                       MessageMapper messageMapper,
                       RolePermissionResolver permissionResolver,
                       ObjectMapper objectMapper, CampusScope campusScope) {
        this.muteMapper = muteMapper;
        this.userMapper = userMapper;
        this.messageMapper = messageMapper;
        this.permissionResolver = permissionResolver;
        this.objectMapper = objectMapper;
        this.campusScope = campusScope;
    }

    // ------------------------------------------------------------------
    // 写：禁言 / 解除 / 到期
    // ------------------------------------------------------------------

    /**
     * 禁言用户（{@code mute.apply}）。
     *
     * @param uid      被禁言用户 users.id
     * @param scope    范围集合（已归一化，非空）
     * @param duration 时长；{@code null}=永久
     * @param reason   具体禁言原因
     * @return 新建的禁言记录
     */
    @Audit(action = "mute.apply", targetType = "user", idArg = 0)
    @Transactional
    public MuteRowVO apply(Long uid, Set<String> scope, Duration duration, String reason) {
        CurrentUser cu = PermissionService.require(PermKeys.MUTE_APPLY, "无权限执行禁言");
        requireMutableTarget(uid, cu);

        Set<String> scopes = MuteScope.normalize(scope);
        if (scopes.isEmpty()) {
            throw new IllegalArgumentException("禁言范围不能为空");
        }
        if (duration != null && (duration.isZero() || duration.isNegative())) {
            throw new IllegalArgumentException("禁言时长必须为正");
        }
        String r = requireReason(reason);

        UserMute m = doInsertMute(uid, scopes, duration, r, cu.id());
        return toRow(muteMapper.selectById(m.getId()), null);
    }

    /**
     * 解除某用户的全部生效禁言（{@code mute.lift}）。
     *
     * @param uid 目标用户 users.id
     */
    @Audit(action = "mute.lift", targetType = "user", idArg = 0)
    @Transactional
    public void lift(Long uid) {
        CurrentUser cu = PermissionService.require(PermKeys.MUTE_LIFT, "无权限解除禁言");
        requireTarget(uid, cu);
        doLift(uid, cu.id());
    }

    /**
     * 到期自动解除（供定时任务调用）：把已过期但仍 active 的记录置为失效。
     *
     * @return 处理条数
     */
    @Audit(action = "mute.expire", targetType = "user_mute")
    @Transactional
    public int expireDue() {
        int n = muteMapper.update(null, new LambdaUpdateWrapper<UserMute>()
                .eq(UserMute::getActive, true)
                .isNotNull(UserMute::getExpiresAt)
                .le(UserMute::getExpiresAt, OffsetDateTime.now())
                .set(UserMute::getActive, false));
        if (n > 0) {
            log.info("禁言到期自动解除: {} 条", n);
        } else {
            AuditContext.unchanged();
        }
        return n;
    }

    // ------------------------------------------------------------------
    // 批量：禁言 / 解封（阶段「禁言页改全用户列表」）
    // ------------------------------------------------------------------

    /**
     * 批量禁言（{@code mute.apply}）。逐条独立；已处于禁言中 / 不可禁言者自动跳过。
     *
     * @param uids           目标用户 users.id 列表（自动去重、忽略 null）
     * @param scope          范围集合（原始，内部归一化）
     * @param duration       时长；{@code null}=永久
     * @param reason         具体禁言原因
     * @return applied=成功禁言的 uid，skipped=跳过明细
     */
    @Audit(action = "mute.batch.apply", targetType = "user")
    @Transactional
    public MuteBatchResultVO batchApply(List<Long> uids, List<String> scope, Duration duration, String reason) {
        CurrentUser cu = PermissionService.require(PermKeys.MUTE_APPLY, "无权限批量禁言");
        Set<String> scopes = MuteScope.normalize(scope);
        if (scopes.isEmpty()) {
            throw new IllegalArgumentException("禁言范围不能为空");
        }
        if (duration != null && (duration.isZero() || duration.isNegative())) {
            throw new IllegalArgumentException("禁言时长必须为正");
        }
        String r = requireReason(reason);

        List<Long> ids = dedup(uids);
        MuteBatchResultVO result = new MuteBatchResultVO();
        result.setRequested(ids.size());
        for (Long uid : ids) {
            try {
                requireMutableTarget(uid, cu);
                if (activeMute(uid).isPresent()) {
                    result.addSkip(uid, "已处于禁言中");
                    continue;
                }
                doInsertMute(uid, scopes, duration, r, cu.id());
                result.addApplied(uid);
            } catch (Exception e) {
                result.addSkip(uid, brief(e));
            }
        }
        return result;
    }

    /**
     * 批量解封（{@code mute.lift}）。逐条独立；未处于禁言中者自动跳过。
     *
     * @param uids 目标用户 users.id 列表（自动去重、忽略 null）
     * @return applied=成功解封的 uid，skipped=跳过明细
     */
    @Audit(action = "mute.batch.lift", targetType = "user")
    @Transactional
    public MuteBatchResultVO batchLift(List<Long> uids) {
        CurrentUser cu = PermissionService.require(PermKeys.MUTE_LIFT, "无权限批量解除禁言");
        List<Long> ids = dedup(uids);
        MuteBatchResultVO result = new MuteBatchResultVO();
        result.setRequested(ids.size());
        for (Long uid : ids) {
            try {
                requireTarget(uid, cu);
                if (activeMute(uid).isEmpty()) {
                    result.addSkip(uid, "未处于禁言中");
                    continue;
                }
                doLift(uid, cu.id());
                result.addApplied(uid);
            } catch (Exception e) {
                result.addSkip(uid, brief(e));
            }
        }
        return result;
    }

    /**
     * 系统发起禁言（供敏感词自动处罚调用）：<b>无权限点校验</b>，best-effort。
     *
     * <p>保护：站点所有者、持 {@code mute.apply} 的管理员永不被系统禁言；目标不存在 /
     * 已在禁言中 / 范围为空 → 直接返回 null（不重复处罚）。</p>
     *
     * @return 新建的禁言记录；未执行则 null
     */
    @Transactional
    public MuteRowVO applyBySystem(Long uid, Set<String> scope, Duration duration, String reason) {
        if (uid == null) {
            return null;
        }
        User target = userMapper.selectById(uid);
        if (target == null) {
            return null;
        }
        if (permissionResolver.isProtected(uid)) {
            return null;
        }
        try {
            Set<String> perms = permissionResolver.effectivePermissions(uid, target.getPermission());
            if (perms != null && perms.contains(PermKeys.MUTE_APPLY)) {
                return null;
            }
        } catch (Exception e) {
            log.debug("系统禁言：解析目标权限失败，继续: uid={}, err={}", uid, e.toString());
        }
        Set<String> scopes = MuteScope.normalize(scope);
        if (scopes.isEmpty()) {
            return null;
        }
        if (activeMute(uid).isPresent()) {
            return null;
        }
        UserMute m = doInsertMute(uid, scopes, duration, normalizeReason(reason), SYSTEM_USER_ID);
        return toRow(muteMapper.selectById(m.getId()), null);
    }

    // ------------------------------------------------------------------
    // 读：全用户列表 / 历史 / 禁言记录列表 / 当前生效 / 判定
    // ------------------------------------------------------------------

    /**
     * 全用户分页列表（{@code GET /api/admin/mute/users}）。
     *
     * @param status  all | muted | unmuted
     * @param keyword 用户名 / 真实姓名 / UID（可为空）
     */
    public MuteUserPageVO listUsers(String status, String keyword, long page, long size) {
        CurrentUser actor = PermissionService.requireAny(PermKeys.MUTE_APPLY, PermKeys.MUTE_LIFT);
        Long campusId = campusScope.resolve(actor, null, PermKeys.USER_MANAGE_SCHOOL);
        long p = Math.max(1, page);
        long s = Math.min(Math.max(1, size), 200);
        String st = status == null || status.isBlank() ? "all" : status.trim().toLowerCase();
        String kw = keyword == null ? null : keyword.trim();

        LambdaQueryWrapper<User> qw = new LambdaQueryWrapper<User>()
                .eq(campusId != null, User::getCampusId, campusId);
        if (kw != null && !kw.isEmpty()) {
            Long asId = parseId(kw);
            qw.and(w -> {
                w.apply("lower(username) LIKE lower({0})", "%" + kw + "%")
                        .or().apply("lower(realname) LIKE lower({0})", "%" + kw + "%");
                if (asId != null) {
                    w.or().eq(User::getId, asId);
                }
            });
        }
        if ("muted".equals(st)) {
            qw.inSql(User::getId, ACTIVE_MUTE_SUBQUERY);
        } else if ("unmuted".equals(st)) {
            qw.notInSql(User::getId, ACTIVE_MUTE_SUBQUERY);
        }
        qw.orderByAsc(User::getId);

        Page<User> result = userMapper.selectPage(new Page<>(p, s), qw);

        List<Long> uids = new ArrayList<>();
        for (User u : result.getRecords()) {
            uids.add(u.getId());
        }
        Map<Long, List<UserMute>> actives = loadActiveMutesByUser(uids);

        MuteUserPageVO vo = new MuteUserPageVO();
        vo.setTotal(result.getTotal());
        vo.setPage(result.getCurrent());
        vo.setSize(result.getSize());
        for (User u : result.getRecords()) {
            vo.getItems().add(toUserRow(u, actives.get(u.getId())));
        }
        return vo;
    }

    /** 某用户全部禁言记录（含已解除 / 已过期），按禁言时间倒序。 */
    public List<MuteRowVO> history(Long uid) {
        CurrentUser actor = PermissionService.requireAny(PermKeys.MUTE_VIEW, PermKeys.MUTE_APPLY, PermKeys.MUTE_LIFT);
        if (!campusScope.coversAuthor(actor, uid, PermKeys.USER_MANAGE_SCHOOL)) {
            throw new AccessDeniedException("无权查看其他校区用户的禁言记录");
        }
        return historyRows(uid, true);
    }

    public List<MuteRowVO> myHistory() {
        return historyRows(AuthUtils.requireUser().id(), false);
    }

    private List<MuteRowVO> historyRows(Long uid, boolean showOperators) {
        if (uid == null) {
            throw new IllegalArgumentException("用户 id 不能为空");
        }
        List<UserMute> rows = muteMapper.selectList(new LambdaQueryWrapper<UserMute>()
                .eq(UserMute::getUserId, uid)
                .orderByDesc(UserMute::getMutedAt)
                .orderByDesc(UserMute::getId));
        Map<Long, String> names = showOperators ? loadUsernames(rows) : Collections.emptyMap();
        List<MuteRowVO> out = new ArrayList<>();
        for (UserMute m : rows) {
            MuteRowVO row = toRow(m, names);
            if (!showOperators) {
                row.setMutedBy(null);
                row.setLiftedBy(null);
            }
            out.add(row);
        }
        return out;
    }

    /**
     * 分页列出禁言记录（按禁言时间倒序）。
     *
     * @param activeOnly true=只看当前生效（active 且未到期）
     */
    public MutePageVO list(boolean activeOnly, long page, long size) {
        CurrentUser actor = PermissionService.requireAny(PermKeys.MUTE_APPLY, PermKeys.MUTE_LIFT);
        Long campusId = campusScope.resolve(actor, null, PermKeys.USER_MANAGE_SCHOOL);
        long p = Math.max(1, page);
        long s = Math.min(Math.max(1, size), 200);
        OffsetDateTime now = OffsetDateTime.now();

        LambdaQueryWrapper<UserMute> qw = new LambdaQueryWrapper<UserMute>()
                .apply(campusId != null, "user_id IN (SELECT id FROM users WHERE campus_id = {0})", campusId);
        if (activeOnly) {
            qw.eq(UserMute::getActive, true)
                    .and(w -> w.isNull(UserMute::getExpiresAt).or().gt(UserMute::getExpiresAt, now));
        }
        qw.orderByDesc(UserMute::getMutedAt).orderByDesc(UserMute::getId);

        Page<UserMute> result = muteMapper.selectPage(new Page<>(p, s), qw);
        Map<Long, String> names = loadUsernames(result.getRecords());

        MutePageVO vo = new MutePageVO();
        vo.setTotal(result.getTotal());
        vo.setPage(result.getCurrent());
        vo.setSize(result.getSize());
        for (UserMute m : result.getRecords()) {
            vo.getItems().add(toRow(m, names));
        }
        return vo;
    }

    /** 某用户当前生效的禁言（最近一条）；无 → 空。 */
    public Optional<ActiveMute> activeMute(Long uid) {
        List<ActiveMute> list = activeMutes(uid);
        return list.isEmpty() ? Optional.empty() : Optional.of(list.get(0));
    }

    /** 某用户当前生效的禁言清单（按禁言时间倒序）。 */
    public List<ActiveMute> activeMutes(Long uid) {
        if (uid == null) {
            return List.of();
        }
        List<UserMute> rows = muteMapper.selectList(new LambdaQueryWrapper<UserMute>()
                .eq(UserMute::getUserId, uid)
                .eq(UserMute::getActive, true)
                .and(w -> w.isNull(UserMute::getExpiresAt).or().gt(UserMute::getExpiresAt, OffsetDateTime.now()))
                .orderByDesc(UserMute::getMutedAt));
        List<ActiveMute> out = new ArrayList<>();
        for (UserMute m : rows) {
            out.add(new ActiveMute(m.getId(), m.getUserId(), parseScope(m.getScope()),
                    m.getReason(), m.getMutedAt(), m.getExpiresAt()));
        }
        return out;
    }

    /** 命中某范围的首条生效禁言；无 → 空。 */
    public Optional<ActiveMute> blockingMute(Long uid, String scope) {
        for (ActiveMute m : activeMutes(uid)) {
            if (m.covers(scope)) {
                return Optional.of(m);
            }
        }
        return Optional.empty();
    }

    /** 某用户在某范围是否被禁言。 */
    public boolean isMuted(Long uid, String scope) {
        return blockingMute(uid, scope).isPresent();
    }

    // ------------------------------------------------------------------
    // 内部
    // ------------------------------------------------------------------

    private void requireMutableTarget(Long uid, CurrentUser actor) {
        if (actor.id().equals(uid)) {
            throw new IllegalArgumentException("不能禁言自己");
        }
        User target = requireTarget(uid, actor);
        if (permissionResolver.isProtected(uid)) {
            throw new IllegalArgumentException("不能禁言管理员");
        }
        Set<String> targetPerms = permissionResolver.effectivePermissions(uid, target.getPermission());
        if (targetPerms != null && targetPerms.contains(PermKeys.MUTE_APPLY)) {
            throw new IllegalArgumentException("不能禁言管理员");
        }
    }

    /** 锁定校区内的操作对象，避免校区变更与禁言写入交错。 */
    private User requireTarget(Long uid, CurrentUser actor) {
        if (uid == null) {
            throw new IllegalArgumentException("用户 id 不能为空");
        }
        Long campusId = campusScope.resolve(actor, null, PermKeys.USER_MANAGE_SCHOOL);
        if (campusId == null) {
            User target = userMapper.selectById(uid);
            if (target == null) {
                throw new IllegalArgumentException("用户不存在: id=" + uid);
            }
            return target;
        }
        User target = userMapper.selectOne(new LambdaQueryWrapper<User>()
                .eq(User::getId, uid)
                .eq(User::getCampusId, campusId)
                .last("FOR UPDATE"));
        if (target == null) {
            throw new AccessDeniedException("无权操作其他校区的用户");
        }
        return target;
    }

    private String requireReason(String reason) {
        String normalized = normalizeReason(reason);
        if (normalized == null) {
            throw new IllegalArgumentException("请填写具体禁言原因");
        }
        return normalized;
    }

    /** 归一化原因（trim、空串转 null、长度校验）。 */
    private String normalizeReason(String reason) {
        String r = reason == null ? null : reason.trim();
        if (r != null && r.isEmpty()) {
            r = null;
        }
        if (r != null && r.length() > MAX_REASON_LENGTH) {
            throw new IllegalArgumentException("禁言原因不能超过 " + MAX_REASON_LENGTH + " 字");
        }
        return r;
    }

    /** 落库一条禁言记录 + 下发通知；返回插入后的实体（含自增 id）。 */
    private UserMute doInsertMute(Long uid, Set<String> scopes, Duration duration, String reason, Long operatorId) {
        OffsetDateTime now = OffsetDateTime.now();
        UserMute m = new UserMute();
        m.setUserId(uid);
        m.setScope(toJson(scopes));
        m.setReason(reason);
        m.setMutedBy(operatorId);
        m.setMutedAt(now);
        m.setExpiresAt(duration == null ? null : now.plus(duration));
        m.setActive(true);
        muteMapper.insert(m);
        notifyUser(uid, buildApplyNotice(scopes, m.getExpiresAt(), reason));
        return m;
    }

    /** 解除某用户全部生效禁言（无权限校验，供内部 / 批量复用）。 */
    private int doLift(Long uid, Long operatorId) {
        int n = muteMapper.update(null, new LambdaUpdateWrapper<UserMute>()
                .eq(UserMute::getUserId, uid)
                .eq(UserMute::getActive, true)
                .set(UserMute::getActive, false)
                .set(UserMute::getLiftedAt, OffsetDateTime.now())
                .set(UserMute::getLiftedBy, operatorId));
        if (n > 0) {
            notifyUser(uid, "您的禁言已被管理员解除。");
        }
        return n;
    }

    /** 批量取某组用户的「当前生效」禁言（按用户分组）。 */
    private Map<Long, List<UserMute>> loadActiveMutesByUser(Collection<Long> uids) {
        Map<Long, List<UserMute>> map = new LinkedHashMap<>();
        if (uids == null || uids.isEmpty()) {
            return map;
        }
        List<UserMute> rows = muteMapper.selectList(new LambdaQueryWrapper<UserMute>()
                .in(UserMute::getUserId, uids)
                .eq(UserMute::getActive, true)
                .and(w -> w.isNull(UserMute::getExpiresAt).or().gt(UserMute::getExpiresAt, OffsetDateTime.now()))
                .orderByDesc(UserMute::getMutedAt));
        for (UserMute m : rows) {
            map.computeIfAbsent(m.getUserId(), k -> new ArrayList<>()).add(m);
        }
        return map;
    }

    /** 组用户行（含生效禁言汇总）。 */
    private MuteUserRowVO toUserRow(User u, List<UserMute> actives) {
        MuteUserRowVO vo = new MuteUserRowVO();
        vo.setUserId(u.getId());
        vo.setUsername(u.getUsername());
        vo.setRealname(u.getRealname());
        vo.setStatus(u.getStatus());
        boolean muted = actives != null && !actives.isEmpty();
        vo.setMuted(muted);
        if (muted) {
            Set<String> scope = new LinkedHashSet<>();
            boolean permanent = false;
            OffsetDateTime maxExp = null;
            for (UserMute m : actives) {
                scope.addAll(parseScope(m.getScope()));
                if (m.getExpiresAt() == null) {
                    permanent = true;
                } else if (maxExp == null || m.getExpiresAt().isAfter(maxExp)) {
                    maxExp = m.getExpiresAt();
                }
            }
            vo.setScope(new ArrayList<>(scope));
            vo.setPermanent(permanent);
            vo.setExpiresAt(permanent ? null : maxExp);
        }
        return vo;
    }

    /** 站内通知（无通知模块 → 用系统私信下发，发件人 = admin）。 */
    private void notifyUser(Long toUserId, String content) {
        if (toUserId == null || content == null || content.isBlank()) {
            return;
        }
        try {
            Message m = new Message();
            m.setFromId(SYSTEM_USER_ID);
            m.setToId(toUserId);
            m.setContent(content);
            messageMapper.insert(m);
        } catch (Exception e) {
            // 通知失败不影响禁言主流程
            log.warn("下发禁言通知失败: to={}, err={}", toUserId, e.toString());
        }
    }

    private String buildApplyNotice(Collection<String> scopes, OffsetDateTime expiresAt, String reason) {
        StringBuilder sb = new StringBuilder("您已被禁言。");
        sb.append("范围：");
        boolean first = true;
        for (String s : scopes) {
            if (!first) {
                sb.append("、");
            }
            sb.append(MuteScope.labelZh(s));
            first = false;
        }
        sb.append("。");
        sb.append("原因：").append(reason == null || reason.isBlank() ? "未记录具体原因" : reason).append("。");
        if (expiresAt == null) {
            sb.append("解除时间：永久。");
        } else {
            sb.append("解除时间：")
                    .append(expiresAt.atZoneSameInstant(ZoneId.systemDefault())
                            .toLocalDateTime().format(NOTICE_TIME))
                    .append("。");
        }
        sb.append("如对处理有异议，可回复本消息或联系管理员申诉。");
        return sb.toString();
    }

    /** 是否系统自动禁言（敏感词触发）：操作人为系统账号，或原因以「系统·」开头。 */
    private static boolean isSystemMute(UserMute m) {
        if (m == null) {
            return false;
        }
        if (m.getMutedBy() != null && m.getMutedBy() == SYSTEM_USER_ID) {
            return true;
        }
        String r = m.getReason();
        return r != null && r.startsWith("系统·");
    }

    private MuteRowVO toRow(UserMute m, Map<Long, String> names) {
        if (m == null) {
            return null;
        }
        if (names == null) {
            names = loadUsernames(List.of(m));
        }
        MuteRowVO vo = new MuteRowVO();
        vo.setId(m.getId());
        vo.setUserId(m.getUserId());
        vo.setUsername(names.get(m.getUserId()));
        vo.setScope(new ArrayList<>(parseScope(m.getScope())));
        vo.setReason(m.getReason());
        vo.setMutedBy(m.getMutedBy());
        vo.setMutedByName(names.get(m.getMutedBy()));
        vo.setMutedAt(m.getMutedAt());
        vo.setExpiresAt(m.getExpiresAt());
        vo.setActive(Boolean.TRUE.equals(m.getActive()));
        vo.setLiftedAt(m.getLiftedAt());
        vo.setLiftedBy(m.getLiftedBy());
        vo.setLiftedByName(names.get(m.getLiftedBy()));
        vo.setSource(isSystemMute(m) ? "system" : "manual");
        return vo;
    }

    /** 批量取用户名（去重、忽略 null）。 */
    private Map<Long, String> loadUsernames(List<UserMute> rows) {
        Set<Long> ids = new LinkedHashSet<>();
        for (UserMute m : rows) {
            if (m.getUserId() != null) {
                ids.add(m.getUserId());
            }
            if (m.getMutedBy() != null) {
                ids.add(m.getMutedBy());
            }
            if (m.getLiftedBy() != null) {
                ids.add(m.getLiftedBy());
            }
        }
        Map<Long, String> map = new LinkedHashMap<>();
        if (ids.isEmpty()) {
            return map;
        }
        for (User u : userMapper.selectBatchIds(ids)) {
            map.put(u.getId(), u.getUsername());
        }
        return map;
    }

    /** 去重 id 列表（保序、忽略 null）。 */
    private List<Long> dedup(Collection<Long> in) {
        Set<Long> set = new LinkedHashSet<>();
        if (in != null) {
            for (Long id : in) {
                if (id != null) {
                    set.add(id);
                }
            }
        }
        return new ArrayList<>(set);
    }

    /** 字符串转 Long（非数字 → null）。 */
    private Long parseId(String s) {
        try {
            return Long.valueOf(s);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** 异常摘要（供跳过原因）。 */
    private String brief(Exception e) {
        String m = e.getMessage();
        return (m == null || m.isBlank()) ? e.getClass().getSimpleName() : m;
    }

    private String toJson(Set<String> scopes) {
        try {
            return objectMapper.writeValueAsString(new ArrayList<>(scopes));
        } catch (Exception e) {
            throw new IllegalStateException("禁言范围序列化失败", e);
        }
    }

    /** 解析 scope JSON 数组；异常 → 空集。 */
    private Set<String> parseScope(String json) {
        if (json == null || json.isBlank()) {
            return new LinkedHashSet<>();
        }
        try {
            List<String> list = objectMapper.readValue(json, new TypeReference<List<String>>() {
            });
            return list == null ? new LinkedHashSet<>() : new LinkedHashSet<>(list);
        } catch (Exception e) {
            log.warn("禁言范围 JSON 解析失败，按空处理: {}", json);
            return new LinkedHashSet<>();
        }
    }
}
