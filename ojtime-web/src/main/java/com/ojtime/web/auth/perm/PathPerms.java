package com.ojtime.web.auth.perm;

import com.ojtime.web.auth.CurrentUser;
import jakarta.servlet.http.HttpServletRequest;

import java.util.List;

/**
 * 路径 → 权限点 注册表（统一 RBAC，P1/P2）。
 *
 * <p>把原先散在 {@code SecurityConfig} 里的 {@code permitAll()} / {@code authenticated()}
 * 浏览类规则，收口为「该路径需要哪个权限点」。游客（匿名）在 {@link #permissionsOf} 里
 * 得到 {@link RolePermissions#guestKeys()}，因此游客能否访问完全由「游客角色是否含该点」决定。</p>
 *
 * <p>规则按<b>顺序</b>匹配（先匹配到先用）；未命中的路径回落到
 * {@code SecurityConfig} 的其它规则（{@code /api/admin/**} 管理闸门、默认 authenticated）。</p>
 */
public final class PathPerms {

    private PathPerms() {
    }

    /** 一条规则：方法（null=任意）+ 路径前缀/精确匹配 + 需要的权限点（任一即可）。 */
    public record Rule(String method, String path, boolean prefix, String[] perms) {
        boolean matches(String m, String p) {
            if (method != null && !method.equalsIgnoreCase(m)) {
                return false;
            }
            if (prefix) {
                return p.equals(path) || p.startsWith(path + "/");
            }
            return p.equals(path);
        }
    }

    private static final List<Rule> RULES = List.of(
            // ---- 浏览类（游客默认可见） ----
            new Rule("GET", "/api/problems", true, new String[]{PermKeys.PROBLEM_VIEW}),
            new Rule("GET", "/api/tags", true, new String[]{PermKeys.PROBLEM_VIEW}),
            new Rule("GET", "/api/tag-library", true, new String[]{PermKeys.PROBLEM_VIEW}),
            new Rule("GET", "/api/knowledge-tree", true, new String[]{PermKeys.PROBLEM_VIEW}),
            new Rule("GET", "/api/announcements", true, new String[]{PermKeys.ANNOUNCEMENT_VIEW}),
            new Rule("GET", "/api/banners", true, new String[]{PermKeys.ANNOUNCEMENT_VIEW}),
            new Rule("GET", "/api/discussions", true, new String[]{PermKeys.DISCUSS_VIEW}),
            new Rule("GET", "/api/solutions", true, new String[]{PermKeys.SOLUTION_VIEW}),
            new Rule("GET", "/api/ranking", true, new String[]{PermKeys.RANKING_VIEW}),
            new Rule("GET", "/api/rating", true, new String[]{PermKeys.RANKING_VIEW}),
            new Rule("GET", "/api/ladder", true, new String[]{PermKeys.RANKING_VIEW}),
            new Rule("GET", "/api/badges", true, new String[]{PermKeys.RANKING_VIEW}),
            new Rule("GET", "/api/contests", true, new String[]{PermKeys.CONTEST_VIEW}),
            new Rule("GET", "/api/training", true, new String[]{PermKeys.TRAINING_VIEW}),
            new Rule("GET", "/api/shop/goods", true, new String[]{PermKeys.SHOP_VIEW}),
            new Rule("GET", "/api/settings", true, new String[]{PermKeys.SETTINGS_VIEW}),
            new Rule("GET", "/api/status", true, new String[]{PermKeys.SETTINGS_VIEW}),
            new Rule("GET", "/api/links", true, new String[]{PermKeys.SETTINGS_VIEW}),
            new Rule("GET", "/api/s", true, new String[]{PermKeys.SHARE_VIEW}),
            new Rule("GET", "/api/files", true, new String[]{PermKeys.SHARE_VIEW}),
            // 个性化学习规划·学生端（任意 HTTP 方法；学生默认包含 plan.use，游客不含 → 401）。
            // 教练端 /api/admin/kps、/api/admin/problems/kp、/api/admin/classes/*/taught、
            // /api/admin/students/kp-state 等走 /api/admin/** 总闸门 + service 层 require 细判，不在本表。
            new Rule(null, "/api/plan", true, new String[]{PermKeys.PLAN_USE})
    );

    /** 浏览类 GET 路径模式（供 SecurityConfig 的 requestMatchers 使用）。 */
    public static String[] viewPaths() {
        return new String[]{
                "/api/problems/**",
                "/api/tags/**",
                "/api/tag-library/**",
                "/api/knowledge-tree/**",
                "/api/announcements/**",
                "/api/banners/**",
                "/api/discussions/**",
                "/api/solutions/**",
                "/api/ranking/**",
                "/api/rating/**",
                "/api/ladder/**",
                "/api/badges/**",
                "/api/contests/**",
                "/api/training/**",
                "/api/shop/goods/**",
                "/api/settings/**",
                "/api/status/**",
                "/api/links/**",
                "/api/s/**",
                "/api/files/**"
        };
    }

    /** 命中规则则返回所需权限点（任一即可）；未命中返回 null（表示本表不管，交给后续规则）。 */
    public static String[] requiredPerms(HttpServletRequest request) {
        String method = request.getMethod();
        String path = request.getRequestURI();
        if (path == null || !path.startsWith("/api")) {
            return null;
        }
        for (Rule r : RULES) {
            if (r.matches(method, path)) {
                return r.perms();
            }
        }
        return null;
    }

    /** 当前请求主体的权限集：已登录 → 其权限点；游客（匿名）→ 传入的游客权限集。 */
    public static java.util.Set<String> permissionsOf(CurrentUser cu, java.util.Set<String> guestPerms) {
        if (cu == null) {
            return guestPerms == null ? RolePermissions.guestKeys() : guestPerms;
        }
        return cu.permissions() == null ? java.util.Set.of() : cu.permissions();
    }
}
