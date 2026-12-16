package com.ojtime.web.ai.teacher;

import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.common.ApiResult;
import com.ojtime.web.role.UserRoleService;
import com.ojtime.web.ai.teacher.dto.TeacherAiConfigRequest;
import com.ojtime.web.ai.teacher.dto.TeacherAiConfigVO;
import com.ojtime.web.ai.teacher.dto.TeacherAiStatusVO;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 教师个人 AI 配置接口。
 *
 * <p>2026-11-20 站长定：不再共享站点 AI，每位教师配置并使用自己的 AI。
 * 本接口供「管理 → AI 服务配置」页面使用，其他需要 AI 的功能
 * （个人训练拟题、生成学习路线等）统一复用同一份配置。</p>
 *
 * <p>访问条件：教师/管理员身份（{@link UserRoleService#staffUserIds()} 命中）。</p>
 */
@RestController
@RequestMapping("/api/teacher-ai")
public class TeacherAiController {

    private final TeacherAiConfigService service;
    private final UserRoleService userRoleService;
    private final TrainAiClient aiClient;

    public TeacherAiController(TeacherAiConfigService service, UserRoleService userRoleService,
                               TrainAiClient aiClient) {
        this.service = service;
        this.userRoleService = userRoleService;
        this.aiClient = aiClient;
    }

    /** 当前登录教师必须具有教师身份。 */
    private long requireStaff() {
        CurrentUser cu = AuthUtils.requireUser();
        if (!userRoleService.staffUserIds().contains(cu.id())) {
            throw new AccessDeniedException("仅教师或管理员可配置 AI 服务");
        }
        return cu.id();
    }

    /** 读取我自己的 AI 配置（apiKey 掩码回显）。 */
    @GetMapping("/config")
    public ApiResult<?> getMine() {
        requireStaff();
        return ApiResult.ok(service.getMine());
    }

    /** 保存我自己的 AI 配置。apiKey 为空或仅含掩码 = 保留原值。 */
    @PutMapping("/config")
    public ApiResult<?> saveMine(@RequestBody TeacherAiConfigRequest req) {
        requireStaff();
        return ApiResult.ok(service.saveMine(req));
    }

    /** AI 配置状态：是否已配置可用。 */
    @GetMapping("/status")
    public ApiResult<?> status() {
        requireStaff();
        return ApiResult.ok(service.status());
    }

    /**
     * 测试连接：用当前教师自己的配置发一次最小请求，验证 baseUrl / model / apiKey 是否真的可用。
     */
    @GetMapping("/config/test")
    public ApiResult<?> test() {
        long uid = requireStaff();
        var cfg = service.findOwnProvider(uid);
        if (cfg == null) {
            return ApiResult.ok(java.util.Map.of("ok", false, "message", "尚未配置 AI，请先保存配置再测试"));
        }
        try {
            String reply = aiClient.chat(cfg, "你是连接测试助手。", "请只回复两个字：正常");
            String shortReply = reply == null ? "" : reply.trim();
            if (shortReply.length() > 80) {
                shortReply = shortReply.substring(0, 80) + "…";
            }
            return ApiResult.ok(java.util.Map.of(
                "ok", true,
                "message", "连接正常（模型 " + cfg.getModel() + " 已响应）",
                "reply", shortReply));
        } catch (Exception e) {
            return ApiResult.ok(java.util.Map.of(
                "ok", false,
                "message", "连接失败：" + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage())));
        }
    }
}
