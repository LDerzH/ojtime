package com.ojtime.web.promotion;

import com.ojtime.web.common.ApiResult;
import com.ojtime.web.promotion.dto.PromotionPlanVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 「新的学年」学年末升年级接口（阶段99）。
 *
 * <ul>
 *   <li>{@code GET  /api/admin/grade-promotion/preview} 预览（需 identity.admin／管理员）</li>
 *   <li>{@code POST /api/admin/grade-promotion/apply}   执行（需 identity.admin／管理员；单事务）</li>
 * </ul>
 *
 * <p>{@code /api/admin/grade-promotion/**} 在 SecurityConfig 有专门的 URL 闸门
 * （放行持有 identity.admin 的管理员），具体权限点仍由
 * {@link GradePromotionService} 校验。</p>
 */
@RestController
public class GradePromotionController {

    private final GradePromotionService gradePromotionService;

    public GradePromotionController(GradePromotionService gradePromotionService) {
        this.gradePromotionService = gradePromotionService;
    }

    /** GET /api/admin/grade-promotion/preview 预览升年级计划（只读）。 */
    @GetMapping("/api/admin/grade-promotion/preview")
    public ApiResult<PromotionPlanVO> preview(
            @org.springframework.web.bind.annotation.RequestParam(required = false) Long campusId) {
        return ApiResult.ok(gradePromotionService.preview(campusId));
    }

    /** POST /api/admin/grade-promotion/apply 执行升年级。 */
    @PostMapping("/api/admin/grade-promotion/apply")
    public ApiResult<PromotionPlanVO> apply(
            @org.springframework.web.bind.annotation.RequestParam(required = false) Long campusId) {
        return ApiResult.ok(gradePromotionService.apply(campusId));
    }
}
