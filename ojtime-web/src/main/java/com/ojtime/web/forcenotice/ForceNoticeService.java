package com.ojtime.web.forcenotice;

import com.ojtime.web.live.LiveUpdates;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.clazz.TeachingScope;
import com.ojtime.web.clazz.mapper.ClazzMapper;
import com.ojtime.web.common.ResourceNotFoundException;
import com.ojtime.web.forcenotice.dto.ForceNoticeCreateRequest;
import com.ojtime.web.forcenotice.dto.ForceNoticeVO;
import com.ojtime.web.forcenotice.entity.ForceNotice;
import com.ojtime.web.forcenotice.entity.ForceNoticeRead;
import com.ojtime.web.forcenotice.mapper.ForceNoticeMapper;
import com.ojtime.web.forcenotice.mapper.ForceNoticeReadMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Objects;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 强制弹窗消息服务。
 *
 * <p>使用场景：赛时修正说明、教师/管理员群发重要通知。用户收到后必须点
 * 「我已知晓」才能关闭弹窗。</p>
 *
 * <p>定向规则：</p>
 * <ul>
 *   <li>{@code all}：全体用户</li>
 *   <li>{@code clazz}：指定班级的成员（clazz_member）</li>
 *   <li>{@code user}：指定用户</li>
 * </ul>
 *
 * <p>权限：教师只能发给自己所教班级的学生；管理员（或站点所有者）可发任意范围。</p>
 */
@Service
public class ForceNoticeService {

    private static final int MAX_TITLE = 200;
    private static final int MAX_CONTENT = 5000;
    private static final String T_ALL = "all";
    private static final String T_CLAZZ = "clazz";
    private static final String T_USER = "user";
    /** 定向到整个校区（多校区改造 R3）。 */
    private static final String T_CAMPUS = "campus";
    private static final String L_URGENT = "urgent";

    private final ForceNoticeMapper noticeMapper;
    private final ForceNoticeReadMapper readMapper;
    private final ObjectMapper objectMapper;
    private final JdbcTemplate jdbcTemplate;
    private final TeachingScope teachingScope;
    private final LiveUpdates live;

    public ForceNoticeService(ForceNoticeMapper noticeMapper,
                              ForceNoticeReadMapper readMapper,
                              ObjectMapper objectMapper,
                              JdbcTemplate jdbcTemplate,
                              TeachingScope teachingScope, LiveUpdates live) {
        this.noticeMapper = noticeMapper;
        this.readMapper = readMapper;
        this.objectMapper = objectMapper;
        this.jdbcTemplate = jdbcTemplate;
        this.teachingScope = teachingScope;
        this.live = live;
    }

    // ------------------------------------------------------------------
    // 管理端：发送 / 列表
    // ------------------------------------------------------------------

    /** 发送一条强制弹窗消息。 */
    @Transactional
    public ForceNoticeVO create(ForceNoticeCreateRequest req) {
        CurrentUser me = PermissionService.require(PermKeys.FORCE_NOTICE_SEND);
        boolean global = me.hasPermission(PermKeys.FORCE_NOTICE_ALL);

        String title = trim(req.getTitle());
        String content = trim(req.getContent());
        if (title == null || title.isEmpty()) {
            throw new IllegalArgumentException("标题不能为空");
        }
        if (content == null || content.isEmpty()) {
            throw new IllegalArgumentException("内容不能为空");
        }
        if (title.length() > MAX_TITLE) {
            throw new IllegalArgumentException("标题过长（最多 " + MAX_TITLE + " 字）");
        }
        if (content.length() > MAX_CONTENT) {
            throw new IllegalArgumentException("内容过长（最多 " + MAX_CONTENT + " 字）");
        }

        String targetType = req.getTargetType() == null ? T_ALL : req.getTargetType().trim();
        if (!T_ALL.equals(targetType) && !T_CLAZZ.equals(targetType) && !T_USER.equals(targetType)
                && !T_CAMPUS.equals(targetType)) {
            throw new IllegalArgumentException("定向类型非法");
        }

        List<Long> targetIds = req.getTargetIds() == null
                ? Collections.emptyList()
                : req.getTargetIds().stream().filter(Objects::nonNull).distinct().toList();

        if (!T_ALL.equals(targetType) && targetIds.isEmpty()) {
            throw new IllegalArgumentException("请选择定向对象");
        }

        if (!global) {
            // 校区定向（多校区改造 R3）：校区级用户只能发本校区
            if (T_CAMPUS.equals(targetType)) {
                Long own = userCampusId(me.id());
                if (own == null || targetIds.size() != 1 || !own.equals(targetIds.get(0))) {
                    throw new AccessDeniedException("只能向本人所在校区发送强制通知");
                }
            }
            Set<Long> classes = teachingScope.classes(me);
            if (!T_CAMPUS.equals(targetType)
                    && !withinTeachingScope(targetType, targetIds, classes, clazzMemberUserIds(classes))) {
                throw new AccessDeniedException("只能向本人负责的班级或班内用户发送强制通知");
            }
            if (req.getContestId() != null && !Boolean.TRUE.equals(jdbcTemplate.queryForObject("""
                    SELECT EXISTS (SELECT 1 FROM contest WHERE id = ? AND owner_id = ? AND NOT deleted)
                    """, Boolean.class, req.getContestId(), me.id()))) {
                throw new AccessDeniedException("只能关联本人负责的比赛");
            }
        }

        String level = req.getLevel() == null ? "normal" : req.getLevel().trim();
        if (!"normal".equals(level) && !L_URGENT.equals(level)) {
            level = "normal";
        }

        ForceNotice n = new ForceNotice();
        n.setTitle(title);
        n.setContent(content);
        n.setSenderId(me.id());
        n.setTargetType(targetType);
        n.setTargetIds(T_ALL.equals(targetType) ? null : toJson(targetIds));
        n.setLevel(level);
        n.setContestId(req.getContestId());
        n.setCreatedAt(OffsetDateTime.now());
        noticeMapper.insert(n);
        publishNotice(targetType, targetIds);

        return toVO(n, Collections.emptySet());
    }

    /**
     * 内部调用：以指定发送人发起强制通知，<b>跳过教师范围校验</b>。
     *
     * <p>仅供服务端内部集成使用（如比赛重要公告自动下发），
     * 调用方必须已自行完成权限与定向范围校验。</p>
     */
    @Transactional
    public ForceNoticeVO createAsSystem(ForceNoticeCreateRequest req, Long senderId) {
        String title = trim(req.getTitle());
        String content = trim(req.getContent());
        if (title == null || title.isEmpty() || content == null || content.isEmpty()) {
            throw new IllegalArgumentException("标题和内容不能为空");
        }
        if (title.length() > MAX_TITLE) {
            title = title.substring(0, MAX_TITLE);
        }
        if (content.length() > MAX_CONTENT) {
            content = content.substring(0, MAX_CONTENT);
        }
        String targetType = req.getTargetType() == null ? T_ALL : req.getTargetType().trim();
        if (!T_ALL.equals(targetType) && !T_CLAZZ.equals(targetType) && !T_USER.equals(targetType)
                && !T_CAMPUS.equals(targetType)) {
            throw new IllegalArgumentException("定向类型非法");
        }
        List<Long> targetIds = req.getTargetIds() == null
                ? Collections.emptyList()
                : req.getTargetIds().stream().filter(Objects::nonNull).distinct().toList();

        String level = req.getLevel() == null ? "normal" : req.getLevel().trim();
        if (!"normal".equals(level) && !L_URGENT.equals(level)) {
            level = "normal";
        }

        ForceNotice n = new ForceNotice();
        n.setTitle(title);
        n.setContent(content);
        n.setSenderId(senderId);
        n.setTargetType(targetType);
        n.setTargetIds(T_ALL.equals(targetType) ? null : toJson(targetIds));
        n.setLevel(level);
        n.setContestId(req.getContestId());
        n.setCreatedAt(OffsetDateTime.now());
        noticeMapper.insert(n);
        publishNotice(targetType, targetIds);
        return toVO(n, Collections.emptySet());
    }

    private void publishNotice(String targetType, List<Long> targetIds) {
        if (T_ALL.equals(targetType)) live.everyone(LiveUpdates.NOTICES);
        else live.changed(LiveUpdates.NOTICES, T_CLAZZ.equals(targetType)
                ? clazzMemberUserIds(Set.copyOf(targetIds))
                : T_CAMPUS.equals(targetType) ? campusMemberUserIds(Set.copyOf(targetIds)) : targetIds);
    }

    /** 某（几）个校区的全部用户 id（多校区改造 R3）。 */
    private Set<Long> campusMemberUserIds(Set<Long> campusIds) {
        if (campusIds.isEmpty()) {
            return Collections.emptySet();
        }
        String in = campusIds.stream().map(String::valueOf).collect(Collectors.joining(","));
        return new HashSet<>(jdbcTemplate.queryForList(
                "SELECT id FROM users WHERE status = 0 AND campus_id IN (" + in + ")", Long.class));
    }

    /** 用户所属校区 id（多校区改造 R3）。 */
    private Long userCampusId(Long userId) {
        try {
            List<Long> ids = jdbcTemplate.queryForList(
                    "SELECT campus_id FROM users WHERE id = ?", Long.class, userId);
            return ids.isEmpty() ? null : ids.get(0);
        } catch (Exception e) {
            return null;
        }
    }

    public record TargetClass(Long id, String name) {}

    public List<TargetClass> targetClasses() {
        CurrentUser me = PermissionService.require(PermKeys.FORCE_NOTICE_SEND);
        boolean global = me.hasPermission(PermKeys.FORCE_NOTICE_ALL);
        Set<Long> allowed = global ? Set.of() : teachingScope.classes(me);
        return jdbcTemplate.query("SELECT id, name FROM clazz WHERE NOT deleted " + ClazzMapper.DISPLAY_ORDER,
                (rs, row) -> new TargetClass(rs.getLong("id"), rs.getString("name")))
                .stream().filter(clazz -> global || allowed.contains(clazz.id())).toList();
    }

    /** 管理端列表（最近 100 条）。 */
    public List<ForceNoticeVO> listRecent() {
        CurrentUser me = PermissionService.require(PermKeys.FORCE_NOTICE_SEND);
        boolean global = me.hasPermission(PermKeys.FORCE_NOTICE_ALL);
        LambdaQueryWrapper<ForceNotice> qw = new LambdaQueryWrapper<>();
        qw.orderByDesc(ForceNotice::getCreatedAt);
        if (!global) qw.eq(ForceNotice::getSenderId, me.id());
        if (global) qw.last("limit 100");
        List<ForceNotice> rows = noticeMapper.selectList(qw);
        if (!global) {
            Set<Long> classes = teachingScope.classes(me);
            Set<Long> users = clazzMemberUserIds(classes);
            rows = rows.stream().filter(n -> withinTeachingScope(
                    n.getTargetType(), fromJson(n.getTargetIds()), classes, users)).limit(100).toList();
        }
        if (rows.isEmpty()) {
            return Collections.emptyList();
        }
        Map<Long, String> senderNames = userNames(rows.stream().map(ForceNotice::getSenderId).toList());
        Map<Long, String> contestTitles = contestTitles(rows);
        return rows.stream()
                .map(r -> toVO(r, Collections.emptySet(), senderNames, contestTitles))
                .toList();
    }

    // ------------------------------------------------------------------
    // 用户端：待弹窗 / 确认
    // ------------------------------------------------------------------

    /**
     * 当前用户待弹窗的强制消息（未读、未过期、且定向命中），按时间升序（先发的先弹）。
     */
    public List<ForceNoticeVO> pending() {
        CurrentUser me = AuthUtils.currentUser();
        if (me == null) {
            return Collections.emptyList();
        }

        // 我的班级集合
        Set<Long> myClazz = userClazzIds(me.id());

        OffsetDateTime now = OffsetDateTime.now();
        LambdaQueryWrapper<ForceNotice> qw = new LambdaQueryWrapper<>();
        qw.and(w -> w.isNull(ForceNotice::getExpiresAt).or().gt(ForceNotice::getExpiresAt, now));
        qw.orderByAsc(ForceNotice::getCreatedAt);
        List<ForceNotice> all = noticeMapper.selectList(qw);
        if (all.isEmpty()) {
            return Collections.emptyList();
        }

        // 已读集合
        Set<Long> readIds = readIdsOf(me.id());

        List<ForceNotice> hit = new ArrayList<>();
        for (ForceNotice n : all) {
            if (readIds.contains(n.getId())) {
                continue;
            }
            if (matchesTarget(n, me, myClazz)) {
                hit.add(n);
            }
        }
        if (hit.isEmpty()) {
            return Collections.emptyList();
        }
        Map<Long, String> senderNames = userNames(hit.stream().map(ForceNotice::getSenderId).toList());
        Map<Long, String> contestTitles = contestTitles(hit);
        return hit.stream().map(n -> toVO(n, readIds, senderNames, contestTitles)).toList();
    }

    /** 标记某条强制消息已确认（幂等）。 */
    @Transactional
    public void ack(Long noticeId) {
        CurrentUser me = AuthUtils.requireUser();
        ForceNotice n = noticeMapper.selectById(noticeId);
        if (n == null) {
            throw new ResourceNotFoundException("通知不存在");
        }
        if (!matchesTarget(n, me, userClazzIds(me.id()))) {
            throw new AccessDeniedException("该通知未发送给当前用户");
        }
        Set<Long> readIds = readIdsOf(me.id());
        if (readIds.contains(noticeId)) {
            return;
        }
        ForceNoticeRead r = new ForceNoticeRead();
        r.setNoticeId(noticeId);
        r.setUserId(me.id());
        r.setReadAt(OffsetDateTime.now());
        try {
            readMapper.insert(r);
            live.changed(LiveUpdates.NOTICES, List.of(me.id()));
        } catch (Exception ignore) {
            // 并发重复插入：主键冲突视为已确认
        }
    }

    // ------------------------------------------------------------------
    // 内部
    // ------------------------------------------------------------------

    /** 该消息的定向是否命中我。 */
    private boolean matchesTarget(ForceNotice n, CurrentUser me, Set<Long> myClazz) {
        String type = n.getTargetType() == null ? T_ALL : n.getTargetType();
        if (T_ALL.equals(type)) {
            return true;
        }
        List<Long> ids = fromJson(n.getTargetIds());
        if (ids.isEmpty()) {
            return false;
        }
        if (T_CLAZZ.equals(type)) {
            for (Long cid : ids) {
                if (myClazz.contains(cid)) {
                    return true;
                }
            }
            return false;
        }
        if (T_USER.equals(type)) {
            return ids.contains(me.id());
        }
        if (T_CAMPUS.equals(type)) {
            Long mine = userCampusId(me.id());
            return mine != null && ids.contains(mine);
        }
        return false;
    }

    private Set<Long> readIdsOf(Long userId) {
        LambdaQueryWrapper<ForceNoticeRead> qw = new LambdaQueryWrapper<>();
        qw.eq(ForceNoticeRead::getUserId, userId);
        return readMapper.selectList(qw).stream()
                .map(ForceNoticeRead::getNoticeId)
                .collect(Collectors.toCollection(HashSet::new));
    }

    private Set<Long> userClazzIds(Long userId) {
        List<Long> ids = jdbcTemplate.queryForList(
                "SELECT clazz_id FROM clazz_member WHERE user_id = ?", Long.class, userId);
        return new HashSet<>(ids);
    }

    static boolean withinTeachingScope(String targetType, List<Long> targets,
                                       Set<Long> classes, Set<Long> users) {
        if (targets.isEmpty()) return false;
        return (T_CLAZZ.equals(targetType) && classes.containsAll(targets))
                || (T_USER.equals(targetType) && users.containsAll(targets))
                || T_CAMPUS.equals(targetType);
    }

    private Set<Long> clazzMemberUserIds(Set<Long> clazzIds) {
        if (clazzIds.isEmpty()) {
            return Collections.emptySet();
        }
        String in = clazzIds.stream().map(String::valueOf).collect(Collectors.joining(","));
        List<Long> ids = jdbcTemplate.queryForList(
                "SELECT DISTINCT user_id FROM clazz_member WHERE clazz_id IN (" + in + ")",
                Long.class);
        return new HashSet<>(ids);
    }

    private Map<Long, String> userNames(List<Long> userIds) {
        List<Long> ids = userIds.stream().filter(Objects::nonNull).distinct().toList();
        if (ids.isEmpty()) {
            return Collections.emptyMap();
        }
        String in = ids.stream().map(String::valueOf).collect(Collectors.joining(","));
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT id, COALESCE(NULLIF(realname, ''), username) AS name FROM users WHERE id IN (" + in + ")");
        return rows.stream().collect(Collectors.toMap(
                r -> ((Number) r.get("id")).longValue(),
                r -> String.valueOf(r.get("name")),
                (a, b) -> a));
    }

    private Map<Long, String> contestTitles(List<ForceNotice> notices) {
        List<Long> ids = notices.stream()
                .map(ForceNotice::getContestId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        if (ids.isEmpty()) {
            return Collections.emptyMap();
        }
        String in = ids.stream().map(String::valueOf).collect(Collectors.joining(","));
        try {
            List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                    "SELECT id, title FROM contest WHERE id IN (" + in + ")");
            return rows.stream().collect(Collectors.toMap(
                    r -> ((Number) r.get("id")).longValue(),
                    r -> String.valueOf(r.get("title")),
                    (a, b) -> a));
        } catch (Exception e) {
            return Collections.emptyMap();
        }
    }

    private ForceNoticeVO toVO(ForceNotice n, Set<Long> readIds) {
        return toVO(n, readIds,
                userNames(Collections.singletonList(n.getSenderId())),
                contestTitles(List.of(n)));
    }

    private ForceNoticeVO toVO(ForceNotice n, Set<Long> readIds,
                               Map<Long, String> senderNames, Map<Long, String> contestTitles) {
        ForceNoticeVO vo = new ForceNoticeVO();
        vo.setId(n.getId());
        vo.setTitle(n.getTitle());
        vo.setContent(n.getContent());
        vo.setSenderId(n.getSenderId() != null && senderNames.containsKey(n.getSenderId()) ? n.getSenderId() : null);
        vo.setSenderName(n.getSenderId() == null ? "系统" : senderNames.getOrDefault(n.getSenderId(), "系统"));
        vo.setTargetType(n.getTargetType());
        vo.setTargetIds(fromJson(n.getTargetIds()));
        vo.setLevel(n.getLevel());
        vo.setContestId(n.getContestId());
        vo.setContestTitle(n.getContestId() == null ? null : contestTitles.get(n.getContestId()));
        vo.setCreatedAt(n.getCreatedAt());
        vo.setExpiresAt(n.getExpiresAt());
        vo.setRead(readIds.contains(n.getId()));
        return vo;
    }

    private String toJson(List<Long> ids) {
        try {
            return objectMapper.writeValueAsString(ids);
        } catch (Exception e) {
            return "[]";
        }
    }

    private List<Long> fromJson(String json) {
        if (json == null || json.isBlank()) {
            return Collections.emptyList();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<List<Long>>() {
            });
        } catch (Exception e) {
            return Collections.emptyList();
        }
    }

    private static String trim(String s) {
        return s == null ? null : s.trim();
    }

}
