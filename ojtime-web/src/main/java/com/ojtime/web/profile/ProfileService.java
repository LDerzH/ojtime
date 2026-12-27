package com.ojtime.web.profile;

import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.RealnameMasker;
import com.ojtime.web.clazz.CampusScope;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.auth.perm.RolePermissions;
import com.ojtime.web.badge.BadgeService;
import com.ojtime.web.badge.dto.BadgeVO;
import com.ojtime.web.common.ResourceNotFoundException;
import com.ojtime.web.profile.dto.ProblemActivityVO;
import com.ojtime.web.profile.dto.ProfileBadgeVO;
import com.ojtime.web.profile.dto.UserProfileStatsVO;
import com.ojtime.web.profile.dto.UserProfileVO;
import com.ojtime.web.profile.mapper.ProfileMapper;
import com.ojtime.web.record.dto.RecordListItemVO;
import com.ojtime.web.record.dto.RecordPageVO;
import com.ojtime.web.record.entity.User;
import com.ojtime.web.record.mapper.UserMapper;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

/**
 * 个人主页服务（{@code /api/users/{id}/profile}、{@code /api/users/{id}/records}）。
 *
 * <p>仅登录可访问（未登录由 SecurityConfig 直接 401，此处再兜底校验一次）。
 * 返回公开资料 + 统计 + 徽章，<b>不泄露邮箱等隐私字段</b>。任意登录用户可看他人主页。</p>
 */
@Service
public class ProfileService {

    /** 提交记录分页默认每页条数 */
    private static final long DEFAULT_SIZE = 20;
    /** 提交记录分页每页上限 */
    private static final long MAX_SIZE = 100;

    private static final ZoneId ACTIVITY_ZONE = ZoneId.of("Asia/Shanghai");

    private final UserMapper userMapper;
    private final ProfileMapper profileMapper;
    private final BadgeService badgeService;
    private final com.ojtime.web.role.RoleService roleService;

    private final RealnameMasker realnameMasker;
    private final CampusScope campusScope;

    public ProfileService(RealnameMasker realnameMasker,
                          UserMapper userMapper,
                          ProfileMapper profileMapper,
                          BadgeService badgeService,
                          com.ojtime.web.role.RoleService roleService,
                          CampusScope campusScope) {
        this.realnameMasker = realnameMasker;
        this.campusScope = campusScope;
        this.userMapper = userMapper;
        this.profileMapper = profileMapper;
        this.badgeService = badgeService;
        this.roleService = roleService;
    }

    /** 个人主页：公开资料 + 统计 + 徽章。 */
    public UserProfileVO profile(Long userId) {
        CurrentUser viewer = AuthUtils.requireUser(); // 未登录 → 401
        User user = requireUser(userId);

        UserProfileStatsVO stats = profileMapper.statsOf(userId);
        if (stats == null) {
            stats = new UserProfileStatsVO();
        }
        int ac = nz(stats.getAcCount());
        int submit = nz(stats.getSubmitCount());
        stats.setAcCount(ac);
        stats.setSubmitCount(submit);
        stats.setRate(rate(ac, submit));
        Long rank = profileMapper.acRank(userId);
        stats.setAcRank(rank == null ? null : rank.intValue());

        List<ProfileBadgeVO> badges = new ArrayList<>();
        for (BadgeVO b : badgeService.listUserBadges(userId)) {
            badges.add(toProfileBadge(b));
        }
        List<ProfileBadgeVO> displayed = new ArrayList<>();
        for (ProfileBadgeVO b : badges) {
            if (Boolean.TRUE.equals(b.getDisplayed())) {
                displayed.add(b);
            }
        }

        UserProfileVO vo = new UserProfileVO();
        vo.setId(user.getId());
        vo.setUsername(user.getUsername());
        // 阶段55：非 staff 看不到他人真名（本人恒可见，故看自己主页仍显真名）
        vo.setRealname(realnameMasker.mask(user.getRealname(), user.getId(), viewer));
        vo.setGrade(user.getGrade());
        vo.setSchool(user.getSchool());
        vo.setCultureClass(user.getCultureClass());
        // 151 个性签名（公开展示）
        vo.setSignature(user.getSignature());
        // 172 提交记录公开开关（供个人主页决定是否展示「查看全部」入口）
        vo.setRecordsPublic(user.getRecordsPublic() == null ? Boolean.TRUE : user.getRecordsPublic());
        // 135 头像：有 avatar_file_id 且未被管理员下架时给出访问地址（否则 null）
        vo.setAvatarUrl(user.getAvatarFileId() == null || user.getAvatarRejectedAt() != null
                ? null : ("/api/files/" + user.getAvatarFileId()));
        vo.setPermissionLevelHint(levelHint(user));
        vo.setCreatedAt(user.getCreatedAt());
        vo.setStats(stats);
        boolean canViewRecords = canViewRecords(user, viewer);
        vo.setCanViewRecords(canViewRecords);
        if (canViewRecords) {
            LocalDate today = LocalDate.now(ACTIVITY_ZONE);
            LocalDate start = today.minusDays(89);
            vo.setProblemActivity(new ProblemActivityVO(start, today, profileMapper.problemActivity(
                    userId, start.atStartOfDay(ACTIVITY_ZONE).toOffsetDateTime(),
                    today.plusDays(1).atStartOfDay(ACTIVITY_ZONE).toOffsetDateTime())));
        }
        vo.setBadges(badges);
        vo.setDisplayedBadges(displayed);

        // 147：「TA 的题解」——发布总数 + 最近 5 条摘要（软删排除，与题解列表同口径）
        Integer solCount = profileMapper.countSolutions(userId);
        vo.setSolutionCount(solCount == null ? 0 : solCount);
        vo.setRecentSolutions(profileMapper.recentSolutions(userId, 5));
        return vo;
    }

    /** 某用户的提交记录分页（登录可见；字段精简：题目/状态/时间/语言）。 */
    public RecordPageVO records(Long userId, long page, long size) {
        CurrentUser viewer = AuthUtils.requireUser(); // 未登录 → 401
        User user = requireUser(userId);
        if (!canViewRecords(user, viewer)) {
            throw new AccessDeniedException("该用户未公开提交记录");
        }

        long p = Math.max(1, page);
        long s = Math.min(Math.max(1, size <= 0 ? DEFAULT_SIZE : size), MAX_SIZE);

        RecordPageVO vo = new RecordPageVO();
        vo.setTotal(profileMapper.countRecords(userId));
        vo.setPage(p);
        vo.setSize(s);
        List<RecordListItemVO> items = profileMapper.recordsPage(userId, s, (p - 1) * s);
        for (RecordListItemVO item : items) {
            item.setRecordId(item.getId());
        }
        vo.setItems(items);
        return vo;
    }

    // ------------------------------------------------------------------
    // 内部
    // ------------------------------------------------------------------

    private boolean canViewRecords(User user, CurrentUser viewer) {
        return isRecordsPublic(user) || user.getId().equals(viewer.id())
                || (PermissionService.viewStaff(viewer, PermKeys.RECORD_VIEW_STAFF)
                && campusScope.withinCampus(viewer, user.getCampusId(), PermKeys.RECORD_VIEW_SCHOOL));
    }

    /** 提交记录是否公开（172）：null 视为公开（与列默认 true 一致）。 */
    private static boolean isRecordsPublic(User user) {
        return user == null || user.getRecordsPublic() == null
                || Boolean.TRUE.equals(user.getRecordsPublic());
    }

    private User requireUser(Long userId) {
        if (userId == null) {
            throw new IllegalArgumentException("userId 不能为空");
        }
        User user = userMapper.selectById(userId);
        if (user == null) {
            throw new ResourceNotFoundException("用户不存在: id=" + userId);
        }
        return user;
    }

    private ProfileBadgeVO toProfileBadge(BadgeVO b) {
        ProfileBadgeVO vo = new ProfileBadgeVO();
        vo.setKey(b.getKey());
        vo.setName(b.getName());
        vo.setDescription(b.getDescription());
        vo.setIcon(b.getIcon());
        vo.setDisplay(b.getDisplay());
        vo.setBgColor(b.getBgColor());
        vo.setTextColor(b.getTextColor());
        vo.setFontSize(b.getFontSize());
        vo.setBold(b.getBold());
        vo.setDisplayed(Boolean.TRUE.equals(b.getDisplayed()));
        return vo;
    }

    /** 角色提示：100+ 管理员 / 10+ 教师 / 其余学生。 */
    /**
     * 展示用「权限级别」提示。
     *
     * <p><b>阶段48</b>：不再读 {@code users.permission} 档位（已废除），改为按该用户的
     * <b>有效权限点</b>推导：含管理员专属点 → 管理员；否则含员工级权限点 → 教师；否则学生。
     * 对迁移后的存量用户与旧档位显示一致。</p>
     */
    private String levelHint(User user) {
        // 身份口径（站长 2026-10-07）：仅按身份标识点判定
        // 管理员 = identity.admin；教师 = identity.teacher（且非 admin）；都没有 = 学生。
        java.util.Set<String> perms = roleService.effectivePermissions(user.getId(), user.getPermission());
        if (perms != null && perms.contains(com.ojtime.web.auth.perm.PermKeys.IDENTITY_ADMIN)) {
            return "管理员";
        }
        if (perms != null && perms.contains(com.ojtime.web.auth.perm.PermKeys.IDENTITY_TEACHER)) {
            return "教师";
        }
        return "学生";
    }

    private static int nz(Integer v) {
        return v == null ? 0 : v;
    }

    /** 通过率：ac / submit，保留两位小数（无提交为 0）。 */
    private static double rate(int ac, int submit) {
        if (submit <= 0) {
            return 0.0;
        }
        return Math.round(ac * 100.0 / submit) / 100.0;
    }
}
