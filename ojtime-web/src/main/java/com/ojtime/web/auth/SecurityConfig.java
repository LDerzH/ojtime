package com.ojtime.web.auth;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ojtime.web.auth.perm.GuestRoleProvider;
import com.ojtime.web.auth.perm.PathPerms;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.RolePermissions;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.common.ApiResult;
import com.ojtime.web.realname.RealnameService;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

import java.nio.charset.StandardCharsets;

/**
 * Spring Security 配置：无状态 JWT 认证 + 基础角色权限。
 *
 * <p>规则：</p>
 * <ul>
 *   <li>公开：注册/登录 {@code /api/auth/register|login}、题面 {@code GET /api/problems/**}、静态页</li>
 *   <li>受保护：{@code /api/admin/**} 需「已登录 + 持有任意管理类权限点」（权限点级闸门，
 *       具体接口再由 Controller/Service 的 {@link PermissionService#require} 精确判定）</li>
 *   <li>其余全部需登录（提交 /api/records、查记录 /api/records/{id}、/api/auth/me 等）</li>
 * </ul>
 * <p>401/403 统一输出 JSON（{@link ApiResult}），不返回 Spring 默认 HTML。</p>
 *
 * <p><b>阶段36：</b>{@code /api/admin/**} 的 URL 级闸门从「permission&gt;=10（教师/管理员）」
 * 改为「持有任意管理类权限点」——即自定义角色用户只要被授予了管理类权限点，
 * 即可穿过 URL 层，由接口内部的权限点校验决定其能否访问。纯学生（仅默认 4 点）仍被 URL 层拒掉。</p>
 *
 * <p><b>阶段48</b>：档位体系废除。{@link JwtAuthenticationFilter} 不再按档位发
 * {@code ROLE_*} 单个角色，而是把用户的权限点集合作为 authorities 下发（前缀 {@code PERM_&lt;key&gt;}）；
 * 本类闸门直接读 {@link CurrentUser#permissions()} 判定，与 authorities 口径一致。</p>
 */
@Configuration
@EnableWebSecurity
public class SecurityConfig {

    private final ObjectMapper objectMapper;
    private final JwtAuthenticationFilter jwtAuthenticationFilter;
    private final RealnameService realnameService;
    private final GuestRoleProvider guestRoleProvider;

    public SecurityConfig(ObjectMapper objectMapper,
                          JwtAuthenticationFilter jwtAuthenticationFilter,
                          RealnameService realnameService,
                          GuestRoleProvider guestRoleProvider) {
        this.objectMapper = objectMapper;
        this.jwtAuthenticationFilter = jwtAuthenticationFilter;
        this.realnameService = realnameService;
        this.guestRoleProvider = guestRoleProvider;
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
                .csrf(csrf -> csrf.disable())
                .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        // SSE 流式（/api/ai/chat/stream）在异步 ASYNC dispatch 阶段会重走过滤器链，
                        // 此时 JWT 过滤器不参与、SecurityContext 为空 → 匿名 → AccessDeniedException，
                        // 而响应已提交无法改写 → Tomcat 掐断连接（前端必报“连接中断”）。
                        // 关闭全 dispatcher 类型鉴权后，只在 REQUEST 阶段鉴权；SSE 首次请求仍完整鉴权，
                        // 接口内部还有 AI_USE 权限点二次校验，安全性不降。普通接口行为不变。
                        .shouldFilterAllDispatcherTypes(false)
                        // 注册 / 登录 / 忘记密码 / 重置密码 公开（阶段37）
                        // 151 邮箱换绑验证链接公开（用户可能未登录/换设备点邮件链接）
                        .requestMatchers("/api/auth/register", "/api/auth/login",
                                "/api/auth/forgot-password", "/api/auth/reset-password",
                                "/api/auth/reset-password/verify",
                                "/api/auth/email/change-verify").permitAll()
                        // 系统设置公开读（站点名 / Dashboard 文案，登录页与首页无需登录即可读取）
                        .requestMatchers(HttpMethod.GET, "/api/settings").permitAll()
                        // Studio Contest SDK 静态资源只读代理（仅白名单 contest-sdk.js / contest-sdk.css）
                        .requestMatchers(HttpMethod.GET, "/api/studio/sdk/*").permitAll()
                        // 站内信内部回复接口（站长从 QQ 回复；body secret 鉴权）
                        .requestMatchers(HttpMethod.POST, "/api/internal/pm-reply").permitAll()
                        // 站内信内部发附件（站长从 QQ 发图/文件；form secret 鉴权）
                        .requestMatchers(HttpMethod.POST, "/api/internal/pm-file").permitAll()
                        // 站内信附件临时签名下载（QQ 转发侧拉原图；URL 签名 + 过期鉴权）
                        .requestMatchers(HttpMethod.GET, "/api/internal/pm-file/*").permitAll()
                        // AI 造题任务回填接口（造题 agent 写回进度/结果；body secret 鉴权）172
                        .requestMatchers(HttpMethod.POST, "/api/internal/ai-task-update").permitAll()
                        // AI 造题·对话式回话接口（造题 agent 写回对话回复；body secret 鉴权）173
                        .requestMatchers(HttpMethod.POST, "/api/internal/ai-maker-reply").permitAll()
                        // 云剪贴板（157）：公开条目 GET /api/pastes/{shortId} 匿名可读；
                        // 私有条目由 PasteService.get() 内部判定（非本人 → 404）。
                        // 列表/新建/编辑/删除仍走下方 anyRequest().authenticated()（必须登录）。
                        .requestMatchers(HttpMethod.GET, "/api/pastes/*").permitAll()
                        // 测试数据/checker 查看（员工：持有 problem.view.staff 即可，
                        // 含自定义角色）—— 必须放在题面 permitAll 之前，否则会被 /** 吞掉；
                        // 与 ProblemController.getData()/getChecker() 内的 problem.view.staff 校验一致
                        .requestMatchers(HttpMethod.GET, "/api/problems/*/data", "/api/problems/*/data/file",
                                "/api/problems/*/data/download", "/api/problems/*/data/file/download")
                            .access(anyOfGate(PermKeys.PROBLEM_VIEW_STAFF, PermKeys.PROBLEM_DATA_CAMPUS))
                        .requestMatchers(HttpMethod.GET, "/api/problems/*/checker")
                            .access(anyOfGate(PermKeys.PROBLEM_VIEW_STAFF))
                        // 静态验证页
                        .requestMatchers("/", "/index.html", "/admin.html", "/favicon.ico", "/error").permitAll()
                        // 年级字典管理（阶段49）：放行持有 grade.manage 或 system.setting 的用户。
                        // 必须放在 /api/admin/** 总闸门之前，否则只持有 grade.manage 的自定义角色
                        // 会被「任意管理类权限点」闸门拦下（grade.manage 属管理员专属点，不在员工集内）。
                        .requestMatchers("/api/admin/grades", "/api/admin/grades/**")
                            .access(anyOfGate(PermKeys.GRADE_MANAGE, PermKeys.SYSTEM_SETTING))
                        // 学年末升年级（阶段99）：仅管理员（identity.admin）可访问。
                        .requestMatchers("/api/admin/grade-promotion", "/api/admin/grade-promotion/**")
                            .access(anyOfGate(PermKeys.IDENTITY_ADMIN))
                        // 个性化学习规划·学生端（B1 地基）：/api/plan/** 需 plan.use 权限点
                        // （学生默认包含此点；游客/无角色用户被拒，未登录 401、已登录缺点 403）。
                        // 教练端 /api/admin/kps、/api/admin/problems/kp 等走下方 /api/admin/** 总闸门，
                        // 再由各 Controller 的 PermissionService.require 细判 plan.kp.manage 等点。
                        .requestMatchers("/api/plan/**").access(anyOfGate(PermKeys.PLAN_USE))
                        // 学习规划·教练端（B1 地基）：plan.* 非员工级权限点，不在
                        // anyManagementGate 的员工集内，必须在此显式放行（同 grades 先例），
                        // 否则仅持 plan.* 的自定义角色（如 fcm）会被总闸门拦下。
                        // 具体接口仍在 Controller/Service 内 require 精确权限点。
                        .requestMatchers("/api/admin/kps", "/api/admin/kps/**")
                            .access(anyOfGate(PermKeys.PLAN_KP_MANAGE, PermKeys.PLAN_BOARD_VIEW))
                        // 题目标注（B2）：/api/admin/problems/kp、/api/admin/problems/kp/**、
                        // /api/admin/problems/{id}/kp。plan.* 不在员工集内，必须在总闸门前放行。
                        .requestMatchers("/api/admin/problems/kp", "/api/admin/problems/kp/**",
                                "/api/admin/problems/*/kp")
                            .access(anyOfGate(PermKeys.PLAN_LABEL_MANAGE, PermKeys.PLAN_KP_MANAGE,
                                    PermKeys.PLAN_BOARD_VIEW))
                        .requestMatchers("/api/admin/plan", "/api/admin/plan/**")
                            .access(anyOfGate(PermKeys.PLAN_KP_MANAGE, PermKeys.PLAN_LABEL_MANAGE,
                                    PermKeys.PLAN_TEACH_MANAGE, PermKeys.PLAN_BOARD_VIEW,
                                    PermKeys.PLAN_STATE_MANAGE, PermKeys.SYSTEM_SETTING))
                        // 上课勾选（B3）：写=plan.teach.manage；读=teach.manage 或 board.view。
                        // plan.* 不在员工集内，必须在 /api/admin/** 总闸门前放行。
                        .requestMatchers(org.springframework.http.HttpMethod.POST,
                                "/api/admin/classes/*/taught")
                            .access(anyOfGate(PermKeys.PLAN_TEACH_MANAGE))
                        .requestMatchers(org.springframework.http.HttpMethod.GET,
                                "/api/admin/classes/*/taught")
                            .access(anyOfGate(PermKeys.PLAN_TEACH_MANAGE, PermKeys.PLAN_BOARD_VIEW))
                        // 掌握表/看板（B3 数据接口，B6 前端渲染）：仅 plan.board.view。
                        .requestMatchers("/api/admin/classes/*/board", "/api/admin/classes/*/board.csv")
                            .access(anyOfGate(PermKeys.PLAN_BOARD_VIEW))
                        // 手动改状态/批量设起点（B3）：仅 plan.state.manage（fcm 不授此点）。
                        .requestMatchers(org.springframework.http.HttpMethod.PUT,
                                "/api/admin/students/kp-state", "/api/admin/students/kp-state/**")
                            .access(anyOfGate(PermKeys.PLAN_STATE_MANAGE))
                        .requestMatchers(org.springframework.http.HttpMethod.POST,
                                "/api/admin/students/kp-state/**")
                            .access(anyOfGate(PermKeys.PLAN_STATE_MANAGE))
                        // 单生状态查询（B3）：plan.board.view 或 state.manage。
                        .requestMatchers(org.springframework.http.HttpMethod.GET,
                                "/api/admin/students/*/kps", "/api/admin/students/*/kps/**")
                            .access(anyOfGate(PermKeys.PLAN_BOARD_VIEW, PermKeys.PLAN_STATE_MANAGE))
                        // 管理端：需登录 + 持有任意管理类权限点（URL 级闸门）。
                        // 真正的权限判定交给各接口内部的 PermissionService.require(权限点)。
                        // 纯学生（仅发帖/题解/私信/AI 4 点）在 URL 层即被拒。
                        .requestMatchers("/api/admin/anti-ai/**")
                        .access(anyOfGate(PermKeys.ANTI_AI_VIEW, PermKeys.ANTI_AI_MARK, PermKeys.ANTI_AI_REVOKE,
                                PermKeys.ANTI_AI_BROADCAST))
                        .requestMatchers("/api/admin/force-notices", "/api/admin/force-notices/**")
                        .access(anyOfGate(PermKeys.FORCE_NOTICE_SEND))
                        .requestMatchers("/api/admin/**").access(anyManagementGate())
                        // === 统一 RBAC：浏览类路径按权限点判定（游客角色含浏览点即放行）===
                        // 逐组匹配（仅覆盖 PathPerms 中的路径）；未命中的路径继续走下方规则。
                        .requestMatchers(HttpMethod.GET, PathPerms.viewPaths())
                            .access(pathPermGate())
                        // 其余全部需登录
                        .anyRequest().authenticated())
                .exceptionHandling(e -> e
                        .authenticationEntryPoint((request, response, ex) ->
                                writeJson(response, HttpServletResponse.SC_UNAUTHORIZED,
                                        401, "未登录或 token 失效"))
                        .accessDeniedHandler((request, response, ex) ->
                                writeJson(response, HttpServletResponse.SC_FORBIDDEN,
                                        403, "无权限访问该资源")))
                // JWT 认证过滤器（先注册，后续闸门以它为锚点）
                .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class)
                // 实名硬闸门（阶段50）：必须注册在 JWT 过滤器「之后」，此时 CurrentUser 已进 SecurityContext。
                // 注意：这里 new 出来（不声明为 @Bean），避免被 Spring Boot 当作普通 Filter 再注册一遍到
                // servlet 过滤器链（那样会因为 SecurityContext 已清空而失效，且产生重复执行）。
                .addFilterAfter(new RealnameGateFilter(realnameService, objectMapper),
                        JwtAuthenticationFilter.class);
        return http.build();
    }

    private void writeJson(HttpServletResponse response, int httpStatus, int code, String message)
            throws java.io.IOException {
        response.setStatus(httpStatus);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        objectMapper.writeValue(response.getWriter(), ApiResult.error(code, message));
    }

    /**
     * URL 级闸门：需已登录且持有<b>任意管理类权限点</b>（见
     * {@link PermissionService#hasAnyManagement}）。仅持有学生默认 4 点的用户被拒。
     *
     * <p>匿名请求（principal 非 {@link CurrentUser}）放行判定为 false，由
     * {@code ExceptionTranslationFilter} 走 401 入口；已登录但不足权限走 403。</p>
     */
    /**
     * 统一 RBAC 闸门：命中 {@link PathPerms} 的路径要求对应权限点；
     * 未命中 → 放行（交给后续规则：admin 闸门 / 默认认证）。
     *
     * <p>已登录用户用其权限点集合；<b>游客（匿名）用游客权限集</b>
     * （{@link RolePermissions#guestKeys()}）。因此「游客能看什么」由游客角色决定。</p>
     */
    private AuthorizationManager<RequestAuthorizationContext> pathPermGate() {
        return (authentication, context) -> {
            jakarta.servlet.http.HttpServletRequest req = context.getRequest();
            String[] required = PathPerms.requiredPerms(req);
            if (required == null || required.length == 0) {
                return new AuthorizationDecision(true);
            }
            Object principal = authentication.get().getPrincipal();
            boolean anonymous = !(principal instanceof CurrentUser);
            java.util.Set<String> perms = PathPerms.permissionsOf(
                    anonymous ? null : (CurrentUser) principal, guestRoleProvider.permissions());
            for (String key : required) {
                if (perms.contains(key)) {
                    return new AuthorizationDecision(true);
                }
            }
            // 游客缺权限 → 视为「未登录」：抛未认证异常，由入口点返回 401（前端据此跳登录页）
            if (anonymous) {
                throw new org.springframework.security.authentication.InsufficientAuthenticationException(
                        "游客无权限访问该资源，请先登录");
            }
            return new AuthorizationDecision(false);
        };
    }

    private static AuthorizationManager<RequestAuthorizationContext> anyManagementGate() {
        return (authentication, context) -> {
            Object principal = authentication.get().getPrincipal();
            boolean ok = principal instanceof CurrentUser cu && PermissionService.hasAnyManagement(cu);
            return new AuthorizationDecision(ok);
        };
    }

    /**
     * URL 级闸门：需持有 {@code keys} 中<b>任一</b>权限点。
     * 用于 {@code /api/admin} 前缀之外、但需员工权限点的接口（如题面测试数据/checker 查看）。
     */
    private static AuthorizationManager<RequestAuthorizationContext> anyOfGate(String... keys) {
        return (authentication, context) -> {
            Object principal = authentication.get().getPrincipal();
            boolean ok = principal instanceof CurrentUser cu && PermissionService.hasAny(cu, keys);
            return new AuthorizationDecision(ok);
        };
    }
}
