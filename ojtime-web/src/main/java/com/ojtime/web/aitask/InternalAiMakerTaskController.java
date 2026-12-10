package com.ojtime.web.aitask;

import com.ojtime.web.aitask.dto.AiMakerTaskVO;
import com.ojtime.web.aitask.dto.InternalAiMakerTaskUpdateRequest;
import com.ojtime.web.common.ApiResult;
import com.ojtime.web.setting.SystemSettingService;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 内部接口：造题 agent 回填任务进度/结果（172）。
 *
 * <p>鉴权：请求体 secret 必须等于系统设置 {@code pmforward.replySecret}（非空）。
 * 该接口在 SecurityConfig 中 permitAll 放行，安全性完全依赖 secret。</p>
 */
@RestController
@RequestMapping("/api/internal")
public class InternalAiMakerTaskController {

    private final AiMakerTaskService service;
    private final SystemSettingService settingService;

    public InternalAiMakerTaskController(AiMakerTaskService service,
                                         SystemSettingService settingService) {
        this.service = service;
        this.settingService = settingService;
    }

    /**
     * POST /api/internal/ai-task-update
     * body: { secret, taskId, status?, result?, problemId?, problemPid?, error? }
     */
    @PostMapping("/ai-task-update")
    public ApiResult<Map<String, Object>> update(@RequestBody InternalAiMakerTaskUpdateRequest req) {
        String secret = req == null ? null : req.secret();
        String expected = settingService.getRaw("pmforward.replySecret");
        if (expected == null || expected.isBlank() || !expected.equals(secret)) {
            throw new IllegalArgumentException("密钥错误");
        }
        AiMakerTaskVO vo = service.updateFromAgent(req);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("ok", true);
        data.put("taskId", vo.getId());
        data.put("status", vo.getStatus());
        return ApiResult.ok(data);
    }
}
