package com.ojtime.web.aitask;

import com.ojtime.web.aitask.dto.AiMakerTaskPageVO;
import com.ojtime.web.aitask.dto.AiMakerTaskVO;
import com.ojtime.web.aitask.dto.CreateAiMakerTaskRequest;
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
 * AI 造题卡片接口（172）。
 *
 * <p>全部需登录；写/读任务要求教师 / 管理员身份
 * （持 {@code identity.teacher} 或 {@code identity.admin}）。</p>
 */
@RestController
@RequestMapping("/api/ai-task")
public class AiMakerTaskController {

    private final AiMakerTaskService service;

    public AiMakerTaskController(AiMakerTaskService service) {
        this.service = service;
    }

    /**
     * POST /api/ai-task 提交造题需求（教师/管理员）。
     * body：{ prompt }。立即返回 { id, status:queued }，agent 异步干活。
     */
    @PostMapping
    public ApiResult<AiMakerTaskVO> create(@RequestBody CreateAiMakerTaskRequest req) {
        CurrentUser cu = requireTeacherOrAdmin();
        String prompt = req == null ? null : req.prompt();
        return ApiResult.ok(service.create(cu, prompt));
    }

    /** GET /api/ai-task/{id} 查看任务状态/结果（本人或管理员）。 */
    @GetMapping("/{id}")
    public ApiResult<AiMakerTaskVO> get(@PathVariable long id) {
        CurrentUser cu = requireTeacherOrAdmin();
        return ApiResult.ok(service.get(cu, id));
    }

    /** GET /api/ai-task 我的任务列表（倒序分页）；管理员加 all=true 可看全部。 */
    @GetMapping
    public ApiResult<AiMakerTaskPageVO> page(@RequestParam(defaultValue = "1") long page,
                                             @RequestParam(defaultValue = "20") long size,
                                             @RequestParam(defaultValue = "false") boolean all) {
        CurrentUser cu = requireTeacherOrAdmin();
        return ApiResult.ok(service.page(cu, page, size, all));
    }

    /** 教师或管理员身份校验（持 identity.teacher 或 identity.admin）。 */
    private static CurrentUser requireTeacherOrAdmin() {
        return PermissionService.requireAny(PermKeys.IDENTITY_TEACHER, PermKeys.IDENTITY_ADMIN);
    }
}
