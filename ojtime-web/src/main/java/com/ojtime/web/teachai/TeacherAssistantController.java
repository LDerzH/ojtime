package com.ojtime.web.teachai;

import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.common.ApiResult;
import com.ojtime.web.role.UserRoleService;
import com.ojtime.web.teachai.dto.AssistantChatRequest;
import com.ojtime.web.teachai.dto.AssistantConversationDetailVO;
import com.ojtime.web.teachai.dto.AssistantConversationListVO;
import com.ojtime.web.teachai.dto.AssistantStatusVO;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 教师 AI 学情助手接口（/api/teacher-ai/assistant）。
 *
 * <p>访问条件：教师 / 管理员身份（与 {@code /api/teacher-ai/config} 相同）。模型解析复用
 * {@code TeacherAiConfigService.resolveProviders}：教师自己的 AI 配置优先，其次站点授权。</p>
 */
@RestController
@RequestMapping("/api/teacher-ai/assistant")
public class TeacherAssistantController {

    private final TeacherAssistantService service;
    private final UserRoleService userRoleService;
    private final TeacherAiContextService contextService;

    public TeacherAssistantController(TeacherAssistantService service, UserRoleService userRoleService,
                                      TeacherAiContextService contextService) {
        this.service = service;
        this.userRoleService = userRoleService;
        this.contextService = contextService;
    }

    /** 当前登录用户必须是教师 / 管理员（请求线程内校验，失败走 HTTP 403）。 */
    private CurrentUser requireStaff() {
        CurrentUser cu = AuthUtils.requireUser();
        if (cu == null || !userRoleService.staffUserIds().contains(cu.id())) {
            throw new AccessDeniedException("仅教师或管理员可使用 AI 学情助手");
        }
        return cu;
    }

    /** 我的自定义上下文（老师自己写的背景/偏好，提问时随系统提示带给 AI）。 */
    @GetMapping("/context")
    public ApiResult<?> getContext() {
        CurrentUser cu = requireStaff();
        return ApiResult.ok(Map.of("content", contextService.get(cu.id()),
                "maxChars", TeacherAiContextService.MAX_CHARS));
    }

    /** 保存我的自定义上下文（传空串即清空）。 */
    @PutMapping("/context")
    public ApiResult<?> saveContext(@RequestBody Map<String, Object> body) {
        CurrentUser cu = requireStaff();
        Object raw = body == null ? null : body.get("content");
        String saved = contextService.save(cu.id(), raw == null ? "" : String.valueOf(raw));
        return ApiResult.ok(Map.of("content", saved, "maxChars", TeacherAiContextService.MAX_CHARS));
    }

    /** 助手状态：是否已有可用 AI、实际使用的模型、引导文案。 */
    @GetMapping("/status")
    public ApiResult<AssistantStatusVO> status() {
        CurrentUser cu = requireStaff();
        return ApiResult.ok(service.status(cu));
    }

    /** 我的会话列表（未删，按更新时间倒序）。 */
    @GetMapping("/conversations")
    public ApiResult<AssistantConversationListVO> conversations() {
        CurrentUser cu = requireStaff();
        return ApiResult.ok(service.listConversations(cu));
    }

    /** 某会话详情（含全部消息与工具调用摘要；非本人 → 404）。 */
    @GetMapping("/conversations/{id}")
    public ApiResult<AssistantConversationDetailVO> conversation(@PathVariable long id) {
        CurrentUser cu = requireStaff();
        return ApiResult.ok(service.getConversation(cu, id));
    }

    /** 软删会话。 */
    @DeleteMapping("/conversations/{id}")
    public ApiResult<Void> deleteConversation(@PathVariable long id) {
        CurrentUser cu = requireStaff();
        service.deleteConversation(cu, id);
        return ApiResult.ok(null);
    }

    /**
     * 流式提问（SSE）。事件：meta（conversationId）/ reasoning（思考增量）/ content（正文增量）/
     * tool（工具调用开始与结束）/ fallback（降级为预取模式）/ done / error。
     */
    @PostMapping(value = "/chat/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter chatStream(@RequestBody AssistantChatRequest req) {
        final CurrentUser cu = requireStaff();
        // 10 分钟上限：最多 5 轮工具调用，每轮上游读取超时 150 秒
        final SseEmitter emitter = new SseEmitter(600_000L);
        ExecutorService pool = Executors.newSingleThreadExecutor();
        pool.submit(() -> {
            try {
                service.streamChat(req, cu, (type, data) -> {
                    try {
                        emitter.send(SseEmitter.event().name(type).data(data));
                    } catch (Exception ignore) {
                        // 客户端已断开
                    }
                }, emitter::complete);
            } catch (Exception e) {
                try {
                    String msg = e.getMessage() == null ? "AI 调用失败" : e.getMessage();
                    emitter.send(SseEmitter.event().name("error").data(Map.of("message", msg)));
                } catch (Exception ignore) {
                    // 客户端已断开
                }
                emitter.complete();
            } finally {
                pool.shutdown();
            }
        });
        return emitter;
    }
}
