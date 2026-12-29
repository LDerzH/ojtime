package com.ojtime.web.solution;

import com.ojtime.web.clazz.ClazzFeatureService;
import com.ojtime.web.common.ApiResult;
import com.ojtime.web.solution.dto.SolutionCreateRequest;
import com.ojtime.web.solution.dto.SolutionReplyRequest;
import com.ojtime.web.solution.dto.SolutionReplyVO;
import com.ojtime.web.solution.dto.SolutionDetailVO;
import com.ojtime.web.solution.dto.SolutionReviewEvent;
import com.ojtime.web.solution.dto.SolutionPageVO;
import com.ojtime.web.solution.dto.SolutionPendingCountVO;
import com.ojtime.web.solution.dto.SolutionReviewRequest;
import com.ojtime.web.solution.dto.SolutionUpdateRequest;
import com.ojtime.web.version.dto.ContentVersionVO;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 题解接口（阶段19·独立模块）。
 *
 * <p>路径挂在 {@code /api/solutions} 下：</p>
 * <ul>
 *   <li>{@code GET} 列表/详情公开可读（SecurityConfig 已对 {@code GET /api/solutions/**} permitAll），
 *       但仅返回对当前用户可见的题解（审核：匿名/普通用户仅 approved；作者看自己全部；审核者看全部）。</li>
 *   <li>写操作需登录，权限点（{@code solution.post} / {@code solution.moderate}）
 *       在 {@link SolutionService} 内校验。</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/solutions")
public class SolutionController {

    private final SolutionService solutionService;
    private final ClazzFeatureService clazzFeatures;
    private final SolutionReplyService solutionReplyService;

    public SolutionController(SolutionService solutionService,
                              SolutionReplyService solutionReplyService, ClazzFeatureService clazzFeatures) {
        this.solutionService = solutionService;
        this.clazzFeatures = clazzFeatures;
        this.solutionReplyService = solutionReplyService;
    }

    /** GET /api/solutions 公开分页列表（problemId / difficulty / keyword / authorId 过滤；status 供本人或审核者筛选）。 */
    @GetMapping
    public ApiResult<SolutionPageVO> list(@RequestParam(defaultValue = "1") long page,
                                          @RequestParam(defaultValue = "20") long size,
                                          @RequestParam(required = false) Long problemId,
                                          @RequestParam(required = false) Integer difficulty,
                                          @RequestParam(required = false) String keyword,
                                          @RequestParam(required = false) Long authorId,
                                          @RequestParam(required = false) String status,
                                          @RequestParam(defaultValue = "false") boolean mine) {
        return ApiResult.ok(solutionService.list(page, size, problemId, difficulty, keyword, authorId, status, mine));
    }

    /** GET /api/solutions/pending-count 待审题解数量（solution.moderate）→ {count}。 */
    @GetMapping("/pending-count")
    public ApiResult<SolutionPendingCountVO> pendingCount() {
        return ApiResult.ok(new SolutionPendingCountVO(solutionService.pendingCount()));
    }

    /** GET /api/solutions/{id} 公开详情（浏览量 +1；仅可见者）。 */
    @GetMapping("/{id}")
    public ApiResult<SolutionDetailVO> get(@PathVariable Long id) {
        SolutionDetailVO vo = solutionService.get(id);
        vo.setReplies(solutionReplyService.listForSolution(id));
        return ApiResult.ok(vo);
    }

    /** POST /api/solutions 发布题解（solution.post；problemId 必填）。学生提交 → 待审。 */
    @PostMapping
    public ApiResult<SolutionDetailVO> create(@RequestBody SolutionCreateRequest req) {
        clazzFeatures.requireCommunityWrite();
        return ApiResult.ok(solutionService.create(req));
    }

    /** PUT /api/solutions/{id} 编辑题解（作者 或 solution.moderate）。 */
    @PutMapping("/{id}")
    public ApiResult<SolutionDetailVO> update(@PathVariable Long id,
                                              @RequestBody SolutionUpdateRequest req) {
        clazzFeatures.requireCommunityWrite();
        return ApiResult.ok(solutionService.update(id, req));
    }

    /** DELETE /api/solutions/{id} 删除题解（作者 或 solution.moderate；软删）。 */
    @DeleteMapping("/{id}")
    public ApiResult<Void> delete(@PathVariable Long id) {
        clazzFeatures.requireCommunityWrite();
        solutionService.delete(id);
        return ApiResult.ok(null);
    }

    /** POST /api/solutions/{id}/replies 回复题解（solution.post）。 */
    @PostMapping("/{id}/replies")
    public ApiResult<SolutionReplyVO> createReply(@PathVariable Long id,
                                                  @RequestBody SolutionReplyRequest req) {
        clazzFeatures.requireCommunityWrite();
        return ApiResult.ok(solutionReplyService.createReply(id, req));
    }

    /** PUT /api/solutions/{id}/replies/{rid} 编辑回复（回复作者 或 solution.moderate）。 */
    @PutMapping("/{id}/replies/{rid}")
    public ApiResult<SolutionReplyVO> updateReply(@PathVariable Long id, @PathVariable Long rid,
                                                  @RequestBody SolutionReplyRequest req) {
        clazzFeatures.requireCommunityWrite();
        return ApiResult.ok(solutionReplyService.updateReply(id, rid, req));
    }

    /** DELETE /api/solutions/{id}/replies/{rid} 删除回复（回复作者 或 solution.moderate；软删）。 */
    @DeleteMapping("/{id}/replies/{rid}")
    public ApiResult<Void> deleteReply(@PathVariable Long id, @PathVariable Long rid) {
        clazzFeatures.requireCommunityWrite();
        solutionReplyService.deleteReply(id, rid);
        return ApiResult.ok(null);
    }

    // ------------------------------------------------------------------
    // 审核（2026-10-07）
    // ------------------------------------------------------------------

    @GetMapping("/{id}/review-history")
    public ApiResult<List<SolutionReviewEvent>> reviewHistory(@PathVariable Long id,
            @RequestParam(defaultValue = "0") long before) {
        return ApiResult.ok(solutionService.reviewHistory(id, before));
    }

    /** POST /api/solutions/{id}/review 审核题解（solution.moderate）；action=approve/reject，reject 必填 reason。 */
    @PostMapping("/{id}/review")
    public ApiResult<SolutionDetailVO> review(@PathVariable Long id,
                                              @RequestBody SolutionReviewRequest req) {
        String action = req == null ? null : req.getAction();
        String reason = req == null ? null : req.getReason();
        return ApiResult.ok(solutionService.review(id, action, reason, req == null ? null : req.getExpectedVersion()));
    }

    // ------------------------------------------------------------------
    // 版本历史
    // ------------------------------------------------------------------

    /** GET /api/solutions/{id}/versions 历史版本列表（作者或版主）。 */
    @GetMapping("/{id}/versions")
    public ApiResult<List<ContentVersionVO>> versions(@PathVariable Long id) {
        return ApiResult.ok(solutionService.versions(id));
    }

    /** GET /api/solutions/{id}/versions/{versionNo} 某历史版本正文（作者或版主）。 */
    @GetMapping("/{id}/versions/{versionNo}")
    public ApiResult<ContentVersionVO> version(@PathVariable Long id, @PathVariable int versionNo) {
        return ApiResult.ok(solutionService.version(id, versionNo));
    }

    /** POST /api/solutions/{id}/versions/{versionNo}/rollback 回滚（版主）。 */
    @PostMapping("/{id}/versions/{versionNo}/rollback")
    public ApiResult<SolutionDetailVO> rollback(@PathVariable Long id, @PathVariable int versionNo) {
        clazzFeatures.requireCommunityWrite();
        return ApiResult.ok(solutionService.rollback(id, versionNo));
    }
}
