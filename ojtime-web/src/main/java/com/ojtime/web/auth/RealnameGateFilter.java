package com.ojtime.web.auth;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ojtime.web.common.ApiResult;
import com.ojtime.web.realname.RealnameService;
import com.ojtime.web.realname.RealnameStatus;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * 实名「硬闸门」过滤器（阶段50）。
 *
 * <p><b>为什么需要它</b>：既有的门禁只靠「角色 → 权限点」——但浏览题目、提交代码、看自己记录、
 * 看公告等接口是<b>公开或登录即可</b>、<b>不经权限点</b>的，因此仅靠权限点拦不住未实名用户。
 * 本过滤器在 {@link JwtAuthenticationFilter} <b>之后</b>运行（此时 {@link CurrentUser} 已解析进
 * SecurityContext），按当前登录用户的<b>实名状态</b>做最后一道硬闸门。</p>
 *
 * <p><b>判定规则</b>（仅作用于 {@code /api/**}；非 API 路径一律放行）：</p>
 * <ul>
 *   <li><b>未登录</b>：放行（公开接口归 SecurityConfig 管；需登录的由 SecurityConfig 返回 401）。</li>
 *   <li><b>豁免者</b>（站点所有者 {@code is_owner} / 持有 {@code user.manage} 或 {@code realname.review}
 *       权限点，见 {@link RealnameService#isExempt}）：完全放行。</li>
 *   <li><b>已通过(2)</b>：放行（正常按角色权限点走）。</li>
 *   <li><b>未提交(0) / 已拒绝(3)</b>：仅放行「基础白名单」路径，其余 403。</li>
 *   <li><b>待审核(1)</b>：基础白名单 + 题目浏览 / 提交记录 / 公告，其余 403。</li>
 * </ul>
 *
 * <p><b>容错</b>：任何异常（拿不到用户、查询失败等）一律<b>放行</b>，避免误伤正常请求——
 * 真闸门失败宁可放过（fail-open），也不要因基础设施抖动把所有人挡在门外。</p>
 */
public class RealnameGateFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(RealnameGateFilter.class);

    // ---------------- 白名单前缀（完整清单见类注释与报告） ----------------

    /** 基础白名单（未提交 / 已拒绝 / 待审 都允许）。 */
    private static final String[] BASE_PREFIXES = {
            "/api/auth",      // 登录/登出/注册/忘记密码/重置密码/改密/me
            "/api/realname",  // 实名提交与查询（含审核接口，审核者本身豁免）
            "/api/settings",  // 站点公开只读配置
            "/api/status",    // 站点实时状态（公开）
            "/api/grades",    // 年级字典（启用项；实名提交表单需要它填「年级」）
            "/api/s",         // 136 分享链接公开下载（/api/s/{token}）；给站外人/未登录看，
                               // 不能因分享者未实名而被闸门拦掉（未登录本就放行，此条避免已登录未实名者被拦）
    };

    /** 待审核追加白名单（题目浏览 / 标签 / 提交与记录 / 公告）。 */
    private static final String[] PENDING_PREFIXES = {
            "/api/records",        // 提交代码 + 看自己的记录（任意方法）
            "/api/studio",         // 与题目自测同门槛的练习调试
            "/api/announcements",  // 站长明确：待审能看公告
    };

    private static final String API_PREFIX = "/api";

    private final RealnameService realnameService;
    private final ObjectMapper objectMapper;

    public RealnameGateFilter(RealnameService realnameService, ObjectMapper objectMapper) {
        this.realnameService = realnameService;
        this.objectMapper = objectMapper;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        try {
            doFilterInternal0(request, response, filterChain);
        } finally {
            // 清理单请求内缓存，防止线程复用串数据（阶段55 真名裁剪）
            com.ojtime.web.auth.perm.RealnameMasker.clearRequestCache();
        }
    }

    private void doFilterInternal0(HttpServletRequest request,
                                   HttpServletResponse response,
                                   FilterChain filterChain) throws ServletException, IOException {
        String path = request.getRequestURI();
        // 只闸 /api/**；静态资源、/error、/ 等非 API 一律放行
        if (path == null || !path.startsWith(API_PREFIX)) {
            filterChain.doFilter(request, response);
            return;
        }
        try {
            CurrentUser cu = AuthUtils.currentUser();
            // 未登录 → 不拦（公开接口自然放行；需登录的由 SecurityConfig 401）
            if (cu == null) {
                filterChain.doFilter(request, response);
                return;
            }
            // 豁免者（Owner / user.manage / realname.review）→ 完全放行
            if (realnameService.isExempt(cu)) {
                filterChain.doFilter(request, response);
                return;
            }
            int status = realnameService.realnameStatusOf(cu.id());
            if (isAllowed(status, request.getMethod(), path)) {
                filterChain.doFilter(request, response);
                return;
            }
            writeForbidden(response, status);
        } catch (Exception e) {
            // fail-open：容错放行，避免基础设施抖动误伤
            log.warn("实名闸门检查异常，放行本次请求: uri={}, err={}", path, e.toString());
            filterChain.doFilter(request, response);
        }
    }

    /** 直接写 403 JSON（沿用 {@link ApiResult} 统一响应风格）。 */
    private void writeForbidden(HttpServletResponse response, int status) throws IOException {
        String message = status == RealnameStatus.PENDING
                ? "实名审核中，暂仅可做题"
                : "请先完成实名认证";
        response.setStatus(HttpServletResponse.SC_FORBIDDEN);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        objectMapper.writeValue(response.getWriter(), ApiResult.error(403, message));
    }

    // ==================================================================
    // 白名单判定（纯函数，便于单测）
    // ==================================================================

    /**
     * 按实名状态判断某 API 请求是否放行。
     *
     * @param status 实名状态（0/1/2/3）
     * @param method HTTP 方法（方法名）
     * @param path   请求路径（{@code request.getRequestURI()}）
     * @return 放行 true；应 403 返回 false
     */
    static boolean isAllowed(int status, String method, String path) {
        if (path == null || !path.startsWith(API_PREFIX)) {
            return true;
        }
        // CORS 预检放行（本项目当前同源部署通常无预检，稳妥起见放行）
        if ("OPTIONS".equalsIgnoreCase(method)) {
            return true;
        }
        if (status == RealnameStatus.APPROVED) {
            return true;
        }
        if (underAny(path, BASE_PREFIXES) || (isGet(method) && "/api/campuses".equals(path))) {
            return true;
        }
        // 157 云剪贴板：公开条目匿名即可读，已登录未实名者打开发来的公开剪贴板链接也不应被拦。
        // 仅放行「查看单条」GET /api/pastes/{shortId}；列表/新建/编辑/删除仍受实名闸门约束。
        if (isPublicPasteRead(method, path)) {
            return true;
        }
        if (status == RealnameStatus.PENDING) {
            return pendingAllowed(method, path);
        }
        return false;
    }

    private static boolean pendingAllowed(String method, String path) {
        // 题目浏览：GET /api/problems/**
        if (isGet(method) && under(path, "/api/problems")) {
            return true;
        }
        // 题目标签：GET /api/tags
        if (isGet(method) && under(path, "/api/tags")) {
            return true;
        }
        // 题目内提交 / 自测运行（POST .../submit、.../run）：与 /api/records 提交同门槛，待审可做题
        if (under(path, "/api/problems")
                && (path.endsWith("/submit") || path.endsWith("/run"))) {
            return true;
        }
        // 提交与记录 / 公告（任意方法）
        return underAny(path, PENDING_PREFIXES);
    }

    private static boolean isGet(String method) {
        return method != null && "GET".equalsIgnoreCase(method);
    }

    /** 157 云剪贴板「查看单条」：仅 GET 且带 shortId 段（{@code /api/pastes/{shortId}}），公开条目匿名可读。 */
    private static boolean isPublicPasteRead(String method, String path) {
        return isGet(method) && path != null && path.startsWith("/api/pastes/");
    }

    private static boolean underAny(String path, String[] prefixes) {
        for (String p : prefixes) {
            if (under(path, p)) {
                return true;
            }
        }
        return false;
    }

    /** path 等于 prefix，或以 prefix + "/" 开头（前缀白名单，避免 /api/settingsX 误命中）。 */
    private static boolean under(String path, String prefix) {
        if (path == null) {
            return false;
        }
        String p = prefix.toLowerCase(Locale.ROOT);
        String q = path.toLowerCase(Locale.ROOT);
        return q.equals(p) || q.startsWith(p + "/");
    }
}
