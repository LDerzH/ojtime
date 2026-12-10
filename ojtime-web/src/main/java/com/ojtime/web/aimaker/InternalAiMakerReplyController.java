package com.ojtime.web.aimaker;

import com.ojtime.web.aimaker.dto.AiMakerMessageVO;
import com.ojtime.web.aimaker.dto.InternalAiMakerReplyRequest;
import com.ojtime.web.common.ApiResult;
import com.ojtime.web.setting.SystemSettingService;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 内部接口：造题 agent 回填对话回复（173）。
 *
 * <p>鉴权：请求体 secret 必须等于系统设置 {@code pmforward.replySecret}（非空）。
 * 该接口在 SecurityConfig 中 permitAll 放行，安全性完全依赖 secret。</p>
 */
@RestController
@RequestMapping("/api/internal")
public class InternalAiMakerReplyController {

    private final AiMakerChatService service;
    private final SystemSettingService settingService;

    public InternalAiMakerReplyController(AiMakerChatService service,
                                          SystemSettingService settingService) {
        this.service = service;
        this.settingService = settingService;
    }

    /**
     * POST /api/internal/ai-maker-reply
     * body: { secret, sessionId, content, problemId?, problemPid? }
     */
    @PostMapping("/ai-maker-reply")
    public ApiResult<Map<String, Object>> reply(@RequestBody InternalAiMakerReplyRequest req) {
        String secret = req == null ? null : req.secret();
        String expected = settingService.getRaw("pmforward.replySecret");
        if (expected == null || expected.isBlank() || !expected.equals(secret)) {
            throw new IllegalArgumentException("密钥错误");
        }
        AiMakerMessageVO vo = service.replyFromAgent(req);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("ok", true);
        data.put("sessionId", req.sessionId());
        data.put("messageId", vo.getId());
        return ApiResult.ok(data);
    }
}
