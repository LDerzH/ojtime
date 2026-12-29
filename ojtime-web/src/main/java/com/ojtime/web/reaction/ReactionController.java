package com.ojtime.web.reaction;

import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.clazz.ClazzFeatureService;
import com.ojtime.web.common.ApiResult;
import com.ojtime.web.solution.SolutionService;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 点赞接口（题解 / 讨论）。所有登录用户可用。
 *
 * <p>审核（2026-10-07）：对题解点赞前先校验目标对当前用户可见
 * （pending/rejected 对非作者/非审核者不可见 → 404），避免对未通过题解刷赞。</p>
 */
@RestController
@RequestMapping("/api/reactions")
public class ReactionController {

    private final ReactionService reactionService;
    private final SolutionService solutionService;
    private final ClazzFeatureService clazzFeatures;

    public ReactionController(ReactionService reactionService, SolutionService solutionService,
                              ClazzFeatureService clazzFeatures) {
        this.reactionService = reactionService;
        this.solutionService = solutionService;
        this.clazzFeatures = clazzFeatures;
    }

    /** POST /api/reactions/{type}/{id}/toggle 点赞 / 取消（登录）。 */
    @PostMapping("/{type}/{id}/toggle")
    public ApiResult<Map<String, Object>> toggle(@PathVariable String type, @PathVariable Long id) {
        CurrentUser cu = clazzFeatures.requireCommunityWrite();
        if (ReactionService.TYPE_SOLUTION.equals(type)) {
            solutionService.requireReactable(id);
        }
        return ApiResult.ok(reactionService.toggle(type, id, cu.id()));
    }
}
