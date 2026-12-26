package com.ojtime.web.avatar;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.clazz.CampusScope;
import com.ojtime.web.moderation.AccountReviewHistory;
import com.ojtime.web.record.entity.User;
import com.ojtime.web.record.mapper.UserMapper;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 头像审核服务（阶段207，被动审核）。
 *
 * <p>只做「事后下架 / 恢复」，上传不拦截：用户上传即展示，管理员检查到问题再下架。</p>
 */
@Service
public class AvatarAuditService {

    private static final int MAX_REASON_LENGTH = 200;

    private final UserMapper userMapper;

    private final AccountReviewHistory reviewHistory;

    private final CampusScope campusScope;

    public AvatarAuditService(UserMapper userMapper, AccountReviewHistory reviewHistory, CampusScope campusScope) {
        this.userMapper = userMapper;
        this.reviewHistory = reviewHistory;
        this.campusScope = campusScope;
    }

    /**
     * 头像列表（只含有头像的用户）。
     *
     * @param status  all / visible / rejected
     * @param page    从 1 开始
     * @param size    每页条数（1~100）
     * @param keyword 用户名/真名模糊搜索，可空
     */
    public Map<String, Object> list(String status, int page, int size, String keyword) {
        CurrentUser actor = PermissionService.require(PermKeys.USER_VIEW, "无权查看头像列表");
        Long campusId = campusScope.resolve(actor, null, PermKeys.USER_VIEW_SCHOOL);

        int p = Math.max(page, 1);
        int s = Math.min(Math.max(size, 1), 100);

        LambdaQueryWrapper<User> qw = new LambdaQueryWrapper<User>()
                .eq(campusId != null, User::getCampusId, campusId);
        // 只看有头像的用户
        qw.isNotNull(User::getAvatarFileId);
        String st = status == null ? "all" : status.trim().toLowerCase();
        if ("visible".equals(st)) {
            qw.isNull(User::getAvatarRejectedAt);
        } else if ("rejected".equals(st)) {
            qw.isNotNull(User::getAvatarRejectedAt);
        }
        String kw = keyword == null ? "" : keyword.trim();
        if (!kw.isEmpty()) {
            qw.and(w -> w.like(User::getUsername, kw).or().like(User::getRealname, kw));
        }
        // 已下架的排前面（方便管理员回看），再按头像上传时间倒序
        qw.orderByDesc(User::getAvatarRejectedAt).orderByDesc(User::getId);

        Page<User> result = userMapper.selectPage(new Page<>(p, s), qw);
        List<Map<String, Object>> items = new ArrayList<>();
        for (User u : result.getRecords()) {
            Map<String, Object> it = new LinkedHashMap<>();
            it.put("userId", u.getId());
            it.put("username", u.getUsername());
            it.put("realname", u.getRealname());
            it.put("fileId", u.getAvatarFileId());
            // 管理员始终能看到头像原图（即便已下架），便于复核
            it.put("avatarUrl", u.getAvatarFileId() == null ? null : "/api/files/" + u.getAvatarFileId());
            boolean rejected = u.getAvatarRejectedAt() != null;
            it.put("rejected", rejected);
            it.put("rejectedAt", u.getAvatarRejectedAt());
            it.put("rejectReason", u.getAvatarRejectReason());
            items.add(it);
        }

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("items", items);
        res.put("total", result.getTotal());
        res.put("page", p);
        res.put("size", s);
        res.put("rejectedCount", countRejected(campusId));
        return res;
    }

    /** 已下架总数（管理后台角标用）。 */
    private long countRejected(Long campusId) {
        LambdaQueryWrapper<User> qw = new LambdaQueryWrapper<User>()
                .eq(campusId != null, User::getCampusId, campusId)
                .isNotNull(User::getAvatarFileId)
                .isNotNull(User::getAvatarRejectedAt);
        Long n = userMapper.selectCount(qw);
        return n == null ? 0L : n;
    }

    /** 下架头像：打上时间与原因，前端随即不再显示。 */
    @Transactional
    public void reject(Long userId, String reason) {
        CurrentUser actor = PermissionService.require(PermKeys.USER_MANAGE, "无权审核头像");
        User u = lockTarget(userId, actor);
        if (u == null) {
            throw new IllegalArgumentException("用户不存在");
        }
        if (u.getAvatarFileId() == null) {
            throw new IllegalArgumentException("该用户未设置头像");
        }
        String r = reason == null ? null : reason.trim();
        if (r == null || r.isEmpty()) {
            throw new IllegalArgumentException("请填写头像下架原因");
        }
        if (r.length() > MAX_REASON_LENGTH) {
            throw new IllegalArgumentException("原因不能超过 " + MAX_REASON_LENGTH + " 字符");
        }
        OffsetDateTime now = OffsetDateTime.now();
        userMapper.update(null, new LambdaUpdateWrapper<User>()
                .eq(User::getId, userId)
                .set(User::getAvatarRejectedAt, now)
                .set(User::getAvatarRejectReason, r));
        reviewHistory.record(userId, "avatar", "reject", r, now);
    }

    /** 恢复显示：清除下架标记。 */
    @Transactional
    public void restore(Long userId) {
        CurrentUser actor = PermissionService.require(PermKeys.USER_MANAGE, "无权审核头像");
        if (lockTarget(userId, actor) == null) {
            return;
        }
        int updated = userMapper.update(null, new LambdaUpdateWrapper<User>()
                .eq(User::getId, userId)
                .isNotNull(User::getAvatarRejectedAt)
                .set(User::getAvatarRejectedAt, null)
                .set(User::getAvatarRejectReason, null));
        if (updated > 0) reviewHistory.record(userId, "avatar", "restore", null, OffsetDateTime.now());
    }

    private User lockTarget(Long userId, CurrentUser actor) {
        Long campusId = campusScope.resolve(actor, null, PermKeys.USER_MANAGE_SCHOOL);
        User target = userMapper.selectOne(new LambdaQueryWrapper<User>()
                .eq(User::getId, userId)
                .eq(campusId != null, User::getCampusId, campusId)
                .last("FOR UPDATE"));
        if (campusId != null && target == null) {
            throw new AccessDeniedException("无权审核其他校区用户的头像");
        }
        return target;
    }
}
