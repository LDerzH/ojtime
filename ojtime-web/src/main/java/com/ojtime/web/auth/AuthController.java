package com.ojtime.web.auth;

import com.ojtime.web.auth.dto.ChangePasswordRequest;
import com.ojtime.web.auth.dto.EmailChangeRequest;
import com.ojtime.web.auth.dto.LoginRequest;
import com.ojtime.web.auth.dto.LoginResponse;
import com.ojtime.web.auth.dto.RegisterRequest;
import com.ojtime.web.auth.dto.RecordsPublicUpdateRequest;
import com.ojtime.web.auth.dto.RenameUsernameRequest;
import com.ojtime.web.auth.dto.SignatureUpdateRequest;
import com.ojtime.web.auth.dto.UserInfoVO;
import com.ojtime.web.auth.emailchange.EmailChangeService;
import com.ojtime.web.auth.passwordreset.PasswordResetService;
import com.ojtime.web.auth.passwordreset.dto.ForgotPasswordRequest;
import com.ojtime.web.auth.passwordreset.dto.ResetPasswordRequest;
import com.ojtime.web.common.ApiResult;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 认证接口。
 */
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;
    private final PasswordResetService passwordResetService;
    private final EmailChangeService emailChangeService;
    private final com.ojtime.web.audit.AuditService auditService;

    public AuthController(AuthService authService, PasswordResetService passwordResetService,
                          EmailChangeService emailChangeService,
                          com.ojtime.web.audit.AuditService auditService) {
        this.authService = authService;
        this.passwordResetService = passwordResetService;
        this.emailChangeService = emailChangeService;
        this.auditService = auditService;
    }

    /** 记录认证类审计事件（控制器层；失败不影响主流程）。 */
    private void audit(String action, Long actorId, String actorName, boolean success, String detail, String ip) {
        try {
            com.ojtime.web.audit.entity.AuditLog e = new com.ojtime.web.audit.entity.AuditLog();
            e.setActorId(actorId);
            e.setActorName(actorName);
            e.setAction(action);
            e.setTargetType("auth");
            e.setTargetId(actorName);
            e.setTargetName(actorName);
            e.setSuccess(success);
            e.setDetail(detail);
            e.setIp(ip);
            auditService.record(e);
        } catch (Exception ex) {
            // 吞掉，不影响认证主流程
        }
    }

    /**
     * POST /api/auth/register 公开注册。
     */
    @PostMapping("/register")
    public ApiResult<UserInfoVO> register(@RequestBody RegisterRequest req) {
        return ApiResult.ok(authService.register(req));
    }

    /**
     * POST /api/auth/login 登录，返回 accessToken + 用户信息。
     */
    @PostMapping("/login")
    public ApiResult<LoginResponse> login(@RequestBody LoginRequest req) {
        return ApiResult.ok(authService.login(req));
    }


    /**
     * POST /api/auth/impersonate 站长代登：无需目标密码，直接以目标用户身份登录。
     *
     * <p>body：{@code { userId }}。<b>仅站点所有者（owner）可调</b>，其他用户（含管理员）一律 403。
     * 目标不能是 owner/system 账号；全程写审计 {@code auth.impersonate}。</p>
     */
    @PostMapping("/impersonate")
    public ApiResult<LoginResponse> impersonate(@RequestBody ImpersonateRequest req) {
        CurrentUser cu = AuthUtils.requireUser();
        if (!authService.isOwner(cu.id())) {
            throw new org.springframework.security.access.AccessDeniedException("无权访问");
        }
        if (req == null || req.userId() == null) {
            throw new IllegalArgumentException("目标用户 ID 不能为空");
        }
        return ApiResult.ok(authService.impersonate(req.userId(), cu.id()));
    }

    /** 代登请求体：目标用户 id。 */
    public record ImpersonateRequest(Long userId) {
    }

    /**
     * POST /api/auth/logout 登出（JWT 无状态，仅记录审计事件；前端自行清除 token）。
     */
    @PostMapping("/logout")
    public ApiResult<Void> logout(HttpServletRequest httpReq) {
        com.ojtime.web.auth.CurrentUser cu = com.ojtime.web.auth.AuthUtils.currentUser();
        if (cu != null) {
            audit("auth.logout", cu.id(), cu.username(), true, null, clientIp(httpReq));
        }
        return ApiResult.ok(null);
    }

    /**
     * GET /api/auth/me 当前用户（需 token）。
     */
    @GetMapping("/me")
    public ApiResult<UserInfoVO> me() {
        return ApiResult.ok(authService.me());
    }

    /**
     * POST /api/auth/change-password 自助修改密码（需 token）。
     *
     * <p>body：{@code { oldPassword, newPassword }}。旧密码错误 → 400；新密码不合规 → 400。
     * 成功后可选地<b>不</b>强制登出：现有 JWT 仍有效（token 里不含密码信息）。</p>
     */
    @PostMapping("/change-password")
    public ApiResult<Void> changePassword(@RequestBody ChangePasswordRequest req) {
        authService.changePassword(req);
        return ApiResult.ok(null);
    }

    /**
     * POST /api/auth/rename 自助修改用户名（需 token，阶段145）。
     *
     * <p>body：{@code { newUsername }}。格式 / 禁用名 / 唯一性 / 7 天冷却 / 哇点费用校验失败 → 400。
     * 终身首次免费，之后每次扣系统设置 {@code user.renameCoinCost} 哇点。</p>
     *
     * @return 更新后的用户信息（含新的 username / 余额 / 下次可改名时间）
     */
    @PostMapping("/rename")
    public ApiResult<UserInfoVO> rename(@RequestBody RenameUsernameRequest req) {
        return ApiResult.ok(authService.renameSelf(req));
    }

    /**
     * PUT /api/auth/signature 自助修改个性签名（需 token，151）。
     *
     * <p>body {@code {signature}}；trim 后 ≤140 字，空串 = 清空。超长 → 400。</p>
     *
     * @return 更新后的用户信息（含新签名）
     */
    @PutMapping("/signature")
    public ApiResult<UserInfoVO> updateSignature(@RequestBody SignatureUpdateRequest req) {
        return ApiResult.ok(authService.updateSignature(req));
    }

    public record SchoolUpdateRequest(String school) {}

    @PutMapping("/school")
    public ApiResult<UserInfoVO> updateSchool(@RequestBody SchoolUpdateRequest request) {
        return ApiResult.ok(authService.updateSchool(request.school()));
    }

    public record CultureClassUpdateRequest(String cultureClass) {}

    @PutMapping("/culture-class")
    public ApiResult<UserInfoVO> updateCultureClass(@RequestBody CultureClassUpdateRequest request) {
        return ApiResult.ok(authService.updateCultureClass(request.cultureClass()));
    }

    /**
     * PUT /api/auth/records-public 自助设置「提交记录公开」（172）。
     *
     * <p>body {@code {recordsPublic}}；true=任何人可看（默认），false=仅本人+教师/管理员。</p>
     */
    @PutMapping("/records-public")
    public ApiResult<UserInfoVO> updateRecordsPublic(@RequestBody RecordsPublicUpdateRequest req) {
        return ApiResult.ok(authService.updateRecordsPublic(req));
    }

    /**
     * PUT /api/auth/show-in-ranking 自助设置「排行榜显示我」开关（阶段206）。
     *
     * <p>仅教师/管理员（持身份权限点）可设置；学生调用返回 403。
     * body {@code {showInRanking}}：true=在排行榜中显示我，false=不显示（默认）。</p>
     */
    @PutMapping("/show-in-ranking")
    public ApiResult<UserInfoVO> updateShowInRanking(@RequestBody com.ojtime.web.auth.dto.ShowInRankingUpdateRequest req) {
        return ApiResult.ok(authService.updateShowInRanking(req));
    }

    /**
     * POST /api/auth/email/change-request 申请换绑邮箱（需 token，151）。
     *
     * <p>body {@code {newEmail, password}}。密码错误 / 格式错 / 与当前相同 / 已被占用 → 400；
     * 邮件服务未配置 → 400。验证邮件发往<b>新邮箱</b>，30 分钟有效。</p>
     */
    @PostMapping("/email/change-request")
    public ApiResult<Map<String, Object>> changeEmailRequest(@RequestBody EmailChangeRequest req,
                                                             HttpServletRequest httpReq) {
        return ApiResult.ok(emailChangeService.requestChange(req, clientIp(httpReq)));
    }

    /**
     * GET /api/auth/email/change-verify?token=xxx 校验并完成换绑（公开，151）。
     *
     * <p>公开：用户可能在不同设备/未登录时点邮件链接。token 无效 / 已用 / 过期 /
     * 新邮箱已被占用 → 400（给出具体原因）。</p>
     */
    @GetMapping("/email/change-verify")
    public ApiResult<Map<String, Object>> verifyEmailChange(
            @RequestParam(value = "token", required = false) String token) {
        return ApiResult.ok(emailChangeService.verifyAndApply(token));
    }

    /**
     * POST /api/auth/forgot-password 公开：申请邮件重置链接。
     *
     * <p>入参 {@code {email}}。<b>无论邮箱是否存在都返回同样的成功文案</b>（防用户枚举）。
     * 邮件服务未配置 → 400 友好提示；同邮箱 60 秒内重复请求 → 429。</p>
     */
    @PostMapping("/forgot-password")
    public ApiResult<Map<String, Object>> forgotPassword(@RequestBody ForgotPasswordRequest req,
                                                         HttpServletRequest httpReq) {
        String ip = clientIp(httpReq);
        Map<String, Object> res = passwordResetService.requestReset(
                req == null ? null : req.getEmail(), ip);
        audit("auth.password.forgot", null, req == null ? null : req.getEmail(), true, null, ip);
        return ApiResult.ok(res);
    }

    /**
     * POST /api/auth/reset-password 公开：用邮件里的 token 设新密码。
     *
     * <p>入参 {@code {token,newPassword}}。token 无效/过期/已用 或 新密码不合规 → 400。</p>
     */
    @PostMapping("/reset-password")
    public ApiResult<Void> resetPassword(@RequestBody ResetPasswordRequest req) {
        if (req == null) {
            throw new IllegalArgumentException("请求体不能为空");
        }
        passwordResetService.resetPassword(req.getToken(), req.getNewPassword());
        audit("auth.password.reset", null, null, true, null, null);
        return ApiResult.ok(null);
    }

    /**
     * GET /api/auth/reset-password/verify?token=xxx 公开：校验 token 是否可用。
     *
     * <p>供前端重置页判断显示「设新密码表单」还是「链接失效」。</p>
     */
    @GetMapping("/reset-password/verify")
    public ApiResult<Map<String, Object>> verifyResetToken(@RequestParam(value = "token", required = false) String token) {
        Map<String, Object> data = new LinkedHashMap<>();
        boolean valid = passwordResetService.verifyToken(token);
        data.put("valid", valid);
        data.put("message", valid ? "链接有效" : "链接无效或已过期");
        return ApiResult.ok(data);
    }

    /** 取真实客户端 IP（优先 X-Forwarded-For 首跳；仅作溯源记录）。 */
    private static String clientIp(HttpServletRequest req) {
        String xff = req.getHeader("X-Forwarded-For");
        if (xff != null && !xff.isBlank()) {
            int comma = xff.indexOf(',');
            String first = (comma > 0 ? xff.substring(0, comma) : xff).trim();
            if (!first.isEmpty()) {
                return first.length() > 64 ? first.substring(0, 64) : first;
            }
        }
        String ra = req.getRemoteAddr();
        return ra == null ? null : (ra.length() > 64 ? ra.substring(0, 64) : ra);
    }
}
