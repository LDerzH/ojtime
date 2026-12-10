package com.ojtime.web.auth;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ojtime.web.common.ApiResult;
import com.ojtime.web.role.RoleService;
import io.jsonwebtoken.Claims;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;

/**
 * JWT 认证过滤器：从 {@code Authorization: Bearer <token>} 解析 token，
 * 校验通过后把 {@link CurrentUser} + 权限点 authorities 放入 SecurityContext。
 *
 * <p>解析失败（签名/过期/格式错）时不抛异常，只清空上下文让请求以匿名身份继续，
 * 由 SecurityConfig 的授权规则决定返回 401 还是放行公开接口。</p>
 *
 * <p><b>阶段41（本次）：</b>token 里的 {@code status} 只是<b>登录时的快照</b>。为了做到
 * 「用户被禁用后立即踢下线」，解析出 {@code userId} 后，会通过 {@link UserStatusCache}
 * （60 秒短缓存 + 改状态主动失效）确认账号<b>当前</b>是否为启用态：</p>
 * <ul>
 *   <li>账号已禁用 / 不存在 → 清空上下文并直接返回 <b>401</b>（消息明确），请求不再继续；</li>
 *   <li>状态正常 → 照旧解析角色权限点并建立认证。</li>
 * </ul>
 * <p>错误 token / 无 token 的行为不变（仍为匿名）。</p>
 */
@Component
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(JwtAuthenticationFilter.class);

    /**
     * 不计入「在线活跃」的接口前缀（轮询/后台自动刷新类）。
     *
     * <p>这些接口由前端自动轮询触发，即使用户不在电脑前、页面最小化也会持续发请求。
     * 如果算入活跃，「在线用户」统计会严重虚高。</p>
     *
     * <p>匹配规则：{@link HttpServletRequest#getRequestURI()} 以任一前缀开头即跳过。</p>
     * <p>注意：提交/自测等用户主动操作产生的轮询（如提交后等待结果）不算，
     * 因为那是用户明确在等待结果、仍在使用网站。只排除「后台静默轮询」类。</p>
     */
    private static final Set<String> NON_ACTIVE_PREFIXES = Set.of(
            "/api/messages/threads",       // 私信会话列表（顶栏 15s 轮询，全局后台）
            "/api/messages/unread-count",  // 私信未读数
            "/api/admin/monitor",          // 运行监控快照（管理员后台轮询）
            "/api/ai-task/",               // AI 造题任务状态轮询
            "/api/admin/teacher-ai/",      // 教师 AI 配置/分析状态轮询
            "/api/ai-maker/"               // AI 造题对话状态轮询
    );

    private final JwtService jwtService;
    private final RoleService roleService;
    private final UserStatusCache userStatusCache;
    private final ActivityTracker activityTracker;
    private final ObjectMapper objectMapper;

    public JwtAuthenticationFilter(JwtService jwtService,
                                   RoleService roleService,
                                   UserStatusCache userStatusCache,
                                   ActivityTracker activityTracker,
                                   ObjectMapper objectMapper) {
        this.jwtService = jwtService;
        this.roleService = roleService;
        this.userStatusCache = userStatusCache;
        this.activityTracker = activityTracker;
        this.objectMapper = objectMapper;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String header = request.getHeader("Authorization");
        String token = null;
        if (header != null && header.startsWith("Bearer ")) {
            token = header.substring(7).trim();
        } else {
            // 兼容：附件/文件下载类直链无法携带 header；仅对这些下载路径允许通过 ?token= 传 JWT。
            String uri = request.getRequestURI();
            boolean downloadPath = uri != null && uri.contains("/attachments/")
                    && uri.endsWith("/download");
            // 私信内图片（2026-10-27）：<img src> 是浏览器原生请求，不会带 Authorization 头，
            // 必须允许 ?token= 传 JWT，否则一律 401 → 图片看不见。
            boolean pmImagePath = uri != null
                    && uri.contains("/api/my-files/")
                    && (uri.endsWith("/pm-image") || uri.contains("/pm-file/"));
            if (downloadPath || pmImagePath) {
                String q = request.getParameter("token");
                if (q != null && !q.isBlank()) {
                    token = q.trim();
                }
            }
        }
        if (token != null) {
            try {
                Claims claims = jwtService.parse(token);
                Long id = Long.parseLong(claims.getSubject());

                // 阶段41：实时校验账号启用状态（60s 缓存；管理员改状态则主动失效 → 立即生效）。
                // 禁用 / 不存在 → 拒绝，不再建立认证（踢下线）。
                UserStatusCache.Status status = userStatusCache.resolve(id);
                if (!status.enabled()) {
                    log.warn("拒绝请求：账号{} userId={} status={} uri={}",
                            status.found() ? "已被禁用" : "不存在",
                            id, status.status(), request.getRequestURI());
                    SecurityContextHolder.clearContext();
                    writeUnauthorized(response, status.found()
                            ? "账号已被禁用，请重新登录"
                            : "账号不存在或已失效，请重新登录");
                    return;
                }

                String username = claims.get("username", String.class);
                int statusClaim = ((Number) claims.get("status")).intValue();

                // 阶段31：解析该用户全部角色的权限点并集。
                // 阶段48：不再读 JWT 里的 permission claim、也不再传档位回退 —— 权限完全由角色决定，
                // 无角色的用户得到空集（不再回退到 users.permission 档位）。
                Set<String> permissions = roleService.effectivePermissions(id, null);
                CurrentUser cu = new CurrentUser(id, username, 0, statusClaim, permissions);
                // 权限点集合直接作为 Spring Security authorities（前缀 PERM_），
                // 与 SecurityConfig 的权限点级闸门保持一致；不再按档位发 ROLE_* 单角色。
                List<GrantedAuthority> authorities = permissions.stream()
                        .map(p -> (GrantedAuthority) new SimpleGrantedAuthority("PERM_" + p))
                        .toList();

                UsernamePasswordAuthenticationToken auth =
                        new UsernamePasswordAuthenticationToken(cu, null, authorities);
                auth.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
                SecurityContextHolder.getContext().setAuthentication(auth);

                // 活跃上报（在线用户统计）：认证成功后 touch，60 秒节流；
                // 绝不影响主流程（内部吞异常，这里再兜一层）。
                // 注意：轮询类接口不计入活跃，避免「在线用户」虚高。
                if (!isNonActiveRequest(request)) {
                    try {
                        activityTracker.touch(id);
                    } catch (Exception ignore) {
                        // 忽略：活跃上报失败不影响请求
                    }
                }
            } catch (Exception e) {
                // 无效 token → 匿名
                SecurityContextHolder.clearContext();
            }
        }
        filterChain.doFilter(request, response);
    }

    /**
     * 判断请求是否属于「不计入活跃」的轮询类接口。
     *
     * <p>用前缀匹配：只要 URI 以 {@link #NON_ACTIVE_PREFIXES} 中任一前缀开头，就算。</p>
     */
    private boolean isNonActiveRequest(HttpServletRequest request) {
        String uri = request.getRequestURI();
        if (uri == null) {
            return false;
        }
        for (String prefix : NON_ACTIVE_PREFIXES) {
            if (uri.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    /** 直接写 401 JSON（与 SecurityConfig 的 401 入口同格式，避免返回 HTML）。 */
    private void writeUnauthorized(HttpServletResponse response, String message) throws IOException {
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        objectMapper.writeValue(response.getWriter(), ApiResult.error(401, message));
    }
}
