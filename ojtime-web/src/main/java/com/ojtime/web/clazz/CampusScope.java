package com.ojtime.web.clazz;

import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.OwnerRegistry;
import com.ojtime.web.record.entity.User;
import com.ojtime.web.record.mapper.UserMapper;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;

/**
 * 校区范围判定（多校区改造 P1，2026-12-25）。
 *
 * <p>口径：教师严格属于一个校区；所有 staff 级权限点默认解释为「本校区」，
 * 跨校区能力由各自的 {@code *.school} 权限点授予（owner / 系统号恒可跨校区）。</p>
 *
 * <p>校区归属<b>实时从 DB 取</b>（不进 JWT）：改校区无需重新登录，也不接受前端声称的校区。</p>
 */
@Component
public class CampusScope {

    private final UserMapper userMapper;

    public CampusScope(UserMapper userMapper) {
        this.userMapper = userMapper;
    }

    /** 用户所属校区 id；未设置返回 null。 */
    public Long campusIdOf(Long userId) {
        if (userId == null) {
            return null;
        }
        User u = userMapper.selectById(userId);
        return u == null ? null : u.getCampusId();
    }

    /** 当前登录用户所属校区 id；未登录/未设置返回 null。 */
    public Long campusIdOf(CurrentUser cu) {
        return cu == null ? null : campusIdOf(cu.id());
    }

    /**
     * 是否具备跨校区（校级）能力：持有该校级权限点，或为 owner / 系统号。
     *
     * @param schoolPermKey 校级权限点（如 {@code problem.view.school}）；可传 null 表示只认 owner
     */
    public boolean canCross(CurrentUser cu, String schoolPermKey) {
        if (cu == null) {
            return false;
        }
        if (OwnerRegistry.isOwnerUsername(cu.username()) || OwnerRegistry.isSystemUsername(cu.username())) {
            return true;
        }
        return schoolPermKey != null && cu.hasPermission(schoolPermKey);
    }

    /**
     * 解析「查询用校区」。
     *
     * <ul>
     *   <li>可跨校区者：返回 {@code requested}（可为 null = 不按校区过滤）</li>
     *   <li>普通教师：强制本人校区；{@code requested} 传了别的校区直接 403</li>
     *   <li>本人未设置校区：403（提示联系管理员）</li>
     * </ul>
     */
    public Long resolve(CurrentUser cu, Long requested, String schoolPermKey) {
        if (canCross(cu, schoolPermKey)) {
            return requested;
        }
        Long own = campusIdOf(cu);
        if (own == null) {
            throw new AccessDeniedException("当前账号未设置所属校区，请联系管理员");
        }
        if (requested != null && !requested.equals(own)) {
            throw new AccessDeniedException("无权访问其他校区的数据");
        }
        return own;
    }

    /** 取本人校区 id，未设置则 403。 */
    public Long requireOwnCampusId(CurrentUser cu) {
        Long own = campusIdOf(cu);
        if (own == null) {
            throw new AccessDeniedException("当前账号未设置所属校区，请联系管理员");
        }
        return own;
    }

    /**
     * 目标对象是否在本人校区范围内（多校区改造 R6c）。
     *
     * @param targetCampusId 目标对象（题目 / 班级 / 学生 / 内容作者…）的校区 id
     * @param schoolPermKey  对应模块的校级权限点（null = 只认 owner / 系统号）
     */
    public boolean withinCampus(CurrentUser cu, Long targetCampusId, String schoolPermKey) {
        if (canCross(cu, schoolPermKey)) {
            return true;
        }
        Long own = campusIdOf(cu);
        return own != null && own.equals(targetCampusId);
    }

    /**
     * 内容审核范围（多校区改造 R6d）：校级（对应 {@code *.moderate.school}）或同校区作者。
     *
     * @param authorId        内容作者 id
     * @param schoolModerateKey 对应的校级审核权限点（如 content.moderate.school）
     */
    public boolean coversAuthor(CurrentUser cu, Long authorId, String schoolModerateKey) {
        return withinCampus(cu, campusIdOf(authorId), schoolModerateKey);
    }

    /** 列表用：校区级审核人只保留本校区作者的条目。 */
    public boolean needsCampusFilter(CurrentUser cu, String schoolModerateKey) {
        return cu != null && !canCross(cu, schoolModerateKey);
    }

    /** 断言写入的校区归属：可跨校区者任意；否则必须是本人校区。 */
    public Long resolveForWrite(CurrentUser cu, Long targetCampusId, String schoolPermKey) {
        if (canCross(cu, schoolPermKey)) {
            if (targetCampusId == null) {
                throw new IllegalArgumentException("校区 id 不能为空");
            }
            return targetCampusId;
        }
        Long own = requireOwnCampusId(cu);
        if (targetCampusId != null && !targetCampusId.equals(own)) {
            throw new AccessDeniedException("无权操作其他校区的数据");
        }
        return own;
    }
}
