package com.ojtime.web.aimaker;

import com.ojtime.web.aimaker.dto.AiMakerMessageVO;
import com.ojtime.web.aimaker.dto.AiMakerSessionDetailVO;
import com.ojtime.web.aimaker.dto.AiMakerSessionPageVO;
import com.ojtime.web.aimaker.dto.AiMakerSessionVO;
import com.ojtime.web.aimaker.dto.FinalizeRequest;
import com.ojtime.web.aimaker.dto.SendMessageRequest;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.common.ApiResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * AI 造题 · 对话式接口（173 · /api/ai-maker）。
 *
 * <p>全部需登录 + 教师/管理员身份（{@code identity.teacher} 或 {@code identity.admin}）。</p>
 */
@RestController
@RequestMapping("/api/ai-maker")
public class AiMakerChatController {

    private final AiMakerChatService service;

    public AiMakerChatController(AiMakerChatService service) {
        this.service = service;
    }

    /** POST /api/ai-maker/session 新建对话 → 返回会话（含 id）。 */
    @PostMapping("/session")
    public ApiResult<AiMakerSessionVO> createSession() {
        CurrentUser cu = requireTeacherOrAdmin();
        return ApiResult.ok(service.createSession(cu));
    }

    /** GET /api/ai-maker/sessions 我的会话列表（倒序分页）；管理员 all=true 可看全部。 */
    @GetMapping("/sessions")
    public ApiResult<AiMakerSessionPageVO> listSessions(@RequestParam(defaultValue = "1") long page,
                                                        @RequestParam(defaultValue = "20") long size,
                                                        @RequestParam(defaultValue = "false") boolean all) {
        CurrentUser cu = requireTeacherOrAdmin();
        return ApiResult.ok(service.listSessions(cu, page, size, all));
    }

    /** GET /api/ai-maker/session/{id} 会话详情（含全部消息，正序）。 */
    @GetMapping("/session/{id}")
    public ApiResult<AiMakerSessionDetailVO> detail(@PathVariable long id) {
        CurrentUser cu = requireTeacherOrAdmin();
        return ApiResult.ok(service.detail(cu, id));
    }

    /** POST /api/ai-maker/session/{id}/message 发送对话消息（异步派发给 agent，前端轮询）。 */
    @PostMapping("/session/{id}/message")
    public ApiResult<AiMakerMessageVO> sendMessage(@PathVariable long id,
                                                   @RequestBody SendMessageRequest req) {
        CurrentUser cu = requireTeacherOrAdmin();
        return ApiResult.ok(service.sendMessage(cu, id, req));
    }

    /** POST /api/ai-maker/session/{id}/finalize 确认上传（硬闸门：此刻才签发令牌派发建题指令）。 */
    @PostMapping("/session/{id}/finalize")
    public ApiResult<AiMakerSessionVO> finalizeUpload(@PathVariable long id,
                                                      @RequestBody(required = false) FinalizeRequest req) {
        CurrentUser cu = requireTeacherOrAdmin();
        return ApiResult.ok(service.finalizeUpload(cu, id, req == null ? null : req.pid()));
    }

    private static CurrentUser requireTeacherOrAdmin() {
        return PermissionService.requireAny(PermKeys.IDENTITY_TEACHER, PermKeys.IDENTITY_ADMIN);
    }
}
