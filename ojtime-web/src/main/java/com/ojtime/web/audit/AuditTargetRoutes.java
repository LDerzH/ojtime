package com.ojtime.web.audit;

/**
 * 审计目标「站内跳转路由」生成（阶段91）。
 *
 * <p>把审计条目的 {@code targetType} / {@code targetId}（配合已解析出的用户 id / 题号 pid）
 * 映射为前端可点击的站内路径，跳转口径集中在后端，前端只管「有 route 就渲染成链接」。</p>
 *
 * <p>约定：</p>
 * <ul>
 *   <li>{@code user}    → {@code /user/{id}}（{@code targetId} 可能是用户名，需 {@code resolvedUserId}）；</li>
 *   <li>{@code problem} → {@code /problems/{pid}}（审计里存的是内部 id，需 {@code problemPid}）；</li>
 *   <li>{@code contest} → {@code /contests/{id}}；</li>
 *   <li>{@code training} → {@code /training/{id}}；</li>
 *   <li>{@code clazz}   → {@code /admin/clazz}（班级无公开详情页，跳管理页）；</li>
 *   <li>其余（{@code order} / {@code auth} / ... 无详情页）→ {@code null}（前端渲染为纯文本）。</li>
 * </ul>
 *
 * <p>纯函数、无外部依赖，便于单测。</p>
 */
final class AuditTargetRoutes {

    private AuditTargetRoutes() {
    }

    /** 管理端班级页（班级无独立公开详情页）。 */
    private static final String CLAZZ_PAGE = "/admin/clazz";

    /**
     * @param targetType     目标类型（可空）
     * @param targetId       目标 id（可空）
     * @param resolvedUserId 已解析出的用户 id（{@code targetType=user} 时用；可空）
     * @param problemPid     已解析出的题目 pid（{@code targetType=problem} 时用；可空）
     * @return 站内路由；无法跳转时返回 {@code null}
     */
    static String route(String targetType, String targetId, Long resolvedUserId, String problemPid) {
        if (targetType == null || targetType.isBlank()) {
            return null;
        }
        switch (targetType) {
            case "user": {
                Long uid = resolvedUserId != null ? resolvedUserId : parseLong(targetId);
                return uid == null ? null : "/user/" + uid;
            }
            case "problem": {
                String pid = problemPid != null && !problemPid.isBlank() ? problemPid.trim() : null;
                return pid == null ? null : "/problems/" + pid;
            }
            case "contest": {
                Long id = parseLong(targetId);
                return id == null ? null : "/contests/" + id;
            }
            case "training": {
                Long id = parseLong(targetId);
                return id == null ? null : "/training/" + id;
            }
            case "clazz":
                return CLAZZ_PAGE;
            case "record":
                return detail("/records/", targetId);
            case "announcement":
                return detail("/announcements/", targetId);
            case "discussion":
                return detail("/discussions/", targetId);
            case "solution":
                return detail("/solutions/", targetId);
            case "auth":
                return resolvedUserId == null ? null : "/user/" + resolvedUserId;
            case "role":
                return "/admin/roles";
            case "report":
                return "/admin/reports";
            case "setting":
                return "/admin/settings";
            case "tag":
            case "knowledge_tag":
                return "/admin/tags";
            case "backup":
                return "/admin/backup";
            default:
                return null;
        }
    }

    private static String detail(String prefix, String targetId) {
        Long id = parseLong(targetId);
        return id == null || id <= 0 ? null : prefix + id;
    }

    private static Long parseLong(String s) {
        if (s == null || s.isBlank()) {
            return null;
        }
        try {
            return Long.parseLong(s.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
