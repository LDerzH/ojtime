package com.ojtime.web.auth.perm;

import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.UnauthorizedException;
import org.springframework.security.access.AccessDeniedException;

import java.util.Set;

/**
 * 权限点校验入口（无状态工具类）。
 *
 * <p>业务代码一律通过本类校验「权限点」，不再出现 {@code permission >= 10 / >= 100} 这类角色数字硬判。
 * <p>角色 → 权限点的映射见 {@link RolePermissions}；当前用户的实际权限点来自
 * {@link CurrentUser#permissions()}（阶段31：登录时按 userId 查其全部角色的并集）。
 * <b>阶段48：档位回退已废除</b> —— {@code permissions} 为 null（未解析的轻量主体）
 * 时一律视为<b>无权限</b>，不再回退到 {@code RolePermissions.of(permission)} 档位映射。</p>
 *
 * <p>约定：</p>
 * <ul>
 *   <li>未登录（{@code cu == null}）→ {@link #has} 恒为 {@code false}；{@link #require} 抛 401。</li>
 *   <li>已登录但缺少权限点 → {@link #require} 抛 {@link AccessDeniedException}（映射 403），
 *       与改造前的失败行为一致。</li>
 * </ul>
 *
 * <p>注：本类当前为无状态静态工具（与同包 {@link AuthUtils} 风格一致，便于零侵入替换）。
 * 若后续引入个人授权表需访问数据库，可平滑改为 Spring 组件（方法签名不变）。</p>
 */
public final class PermissionService {

    private PermissionService() {
    }

    // ------------------------------------------------------------------
    // 查询
    // ------------------------------------------------------------------

    /**
     * 当前用户是否具备某权限点。
     *
     * @param cu  当前登录用户，可为 null（未登录 → false）
     * @param key 权限点（见 {@link PermKeys}）
     */
    public static boolean has(CurrentUser cu, String key) {
        if (cu == null || key == null) {
            return false;
        }
        Set<String> perms = cu.permissions();
        // 阶段48：未解析权限并集（轻量主体）视为无权限，不再回退档位映射
        return perms != null && perms.contains(key);
    }

    /** 当前登录用户是否具备某权限点（未登录 → false）。 */
    public static boolean has(String key) {
        return has(AuthUtils.currentUser(), key);
    }

    /** 当前用户是否具备任一权限点。 */
    public static boolean hasAny(CurrentUser cu, String... keys) {
        if (keys == null) {
            return false;
        }
        for (String key : keys) {
            if (has(cu, key)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 当前用户在某模块的「员工可见」标志（可见非公开 / 他人内容），
     * 用对应模块的 {@code *.view.staff} 点判断。
     */
    public static boolean viewStaff(CurrentUser cu, String moduleViewStaffKey) {
        return has(cu, moduleViewStaffKey);
    }

    // ------------------------------------------------------------------
    // 校验（不通过抛异常）
    // ------------------------------------------------------------------

    /** 校验当前登录用户具备权限点，返回当前用户；未登录 401，缺权限 403。 */
    public static CurrentUser require(String key) {
        return require(key, "无权限执行该操作（缺少权限点: " + key + "）");
    }

    /** 校验当前登录用户具备权限点，返回当前用户；缺权限时用给定文案报 403。 */
    public static CurrentUser require(String key, String message) {
        CurrentUser cu = AuthUtils.requireUser();
        require(cu, key, message);
        return cu;
    }

    /** 校验指定用户具备权限点（{@code cu == null} → 401）。 */
    public static void require(CurrentUser cu, String key) {
        require(cu, key, "无权限执行该操作（缺少权限点: " + key + "）");
    }

    /** 校验指定用户具备权限点（{@code cu == null} → 401；缺权限 → 403）。 */
    public static void require(CurrentUser cu, String key, String message) {
        if (cu == null) {
            throw new UnauthorizedException("未登录或 token 失效");
        }
        if (!has(cu, key)) {
            throw new AccessDeniedException(message);
        }
    }

    /** 校验当前登录用户具备任一权限点，返回当前用户。 */
    public static CurrentUser requireAny(String... keys) {
        CurrentUser cu = AuthUtils.requireUser();
        if (!hasAny(cu, keys)) {
            throw new AccessDeniedException("无权限执行该操作");
        }
        return cu;
    }

    // ------------------------------------------------------------------
    // /api/admin/** URL 级闸门（管理类用户判定）
    // ------------------------------------------------------------------

    /**
     * 当前用户是否拥有「任意管理类权限点」——即权限并集中存在至少一个
     * <b>非</b>全员可达点（见 {@link RolePermissions#isUniversal}）。
     *
     * <p>用途：{@code /api/admin/**} 的 URL 级闸门。只持有学生默认 4 个点
     * （发帖/题解/私信/AI）的纯学生会得到 {@code false}（URL 层直接 403）；
     * 持有任意自定义/教师/管理员权限点的用户得到 {@code true}，放行到控制器，
     * 再由各自的 {@link #require} 精确判定具体权限点。这样既不违背「任何登录用户
     * 都能调管理接口」的红线，又让自定义角色用户能真正访问其有权限的接口。</p>
     *
     * <p><b>阶段48</b>：等价于 {@code RolePermissions.isStaff(cu.permissions())}；
     * {@code permissions} 为 null 一律视为无管理权限（不再回退档位）。</p>
     */
    public static boolean hasAnyManagement(CurrentUser cu) {
        return cu != null && (RolePermissions.isStaff(cu.permissions())
                || hasAny(cu, PermKeys.ANTI_AI_VIEW, PermKeys.ANTI_AI_MARK, PermKeys.ANTI_AI_REVOKE,
                        PermKeys.RECORD_SCORE_MANAGE, PermKeys.RECORD_SCORE_MANAGE_CAMPUS,
                        PermKeys.FORCE_NOTICE_SEND, PermKeys.FORCE_NOTICE_ALL,
                        PermKeys.AWARD_REVIEW,
                        PermKeys.DISCUSS_REVIEW_CAMPUS, PermKeys.CONTENT_REVIEW_CAMPUS));
    }

    /** 校验当前用户拥有任意管理类权限点；未登录 401，缺权限 403。 */
    public static CurrentUser requireAnyManagement() {
        CurrentUser cu = AuthUtils.requireUser();
        if (!hasAnyManagement(cu)) {
            throw new AccessDeniedException("无权限访问管理接口");
        }
        return cu;
    }

    // ------------------------------------------------------------------
    // 辅助
    // ------------------------------------------------------------------
}
