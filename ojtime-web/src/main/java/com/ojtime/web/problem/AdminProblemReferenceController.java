package com.ojtime.web.problem;

import com.ojtime.web.common.ApiResult;
import com.ojtime.web.problem.dto.ProblemReferenceVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 题目管理端只读接口（信息架构重构 B 批）。
 *
 * <p>挂在 {@code /api/admin/problems} 下：URL 层经 SecurityConfig 的管理闸门，
 * 具体权限点 {@code problem.create} 在 {@link ProblemReferenceService} 内校验。</p>
 */
@RestController
@RequestMapping("/api/admin/problems")
public class AdminProblemReferenceController {

    private final ProblemReferenceService problemReferenceService;

    public AdminProblemReferenceController(ProblemReferenceService problemReferenceService) {
        this.problemReferenceService = problemReferenceService;
    }

    /** GET /api/admin/problems/{id}/references 题目反向引用（比赛 / 题单 / 训练节点）。 */
    @GetMapping("/{id}/references")
    public ApiResult<ProblemReferenceVO> references(@PathVariable Long id) {
        return ApiResult.ok(problemReferenceService.references(id));
    }
}
