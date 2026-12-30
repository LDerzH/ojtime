package com.ojtime.web.discussion;

import com.ojtime.web.clazz.ClazzFeatureService;
import com.ojtime.web.common.ApiResult;
import com.ojtime.web.discussion.dto.DiscussionCreateRequest;
import com.ojtime.web.discussion.dto.DiscussionDetailVO;
import com.ojtime.web.discussion.dto.DiscussionModerateRequest;
import com.ojtime.web.discussion.dto.DiscussionPageVO;
import com.ojtime.web.discussion.dto.DiscussionReplyRequest;
import com.ojtime.web.discussion.dto.DiscussionReplyVO;
import com.ojtime.web.discussion.dto.DiscussionUpdateRequest;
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
 * 讨论区接口（阶段17）。
 *
 * <p>路径挂在 {@code /api/discussions} 下：</p>
 * <ul>
 *   <li>{@code GET} 列表/详情公开可读（SecurityConfig 已对 {@code GET /api/discussions/**} permitAll）。</li>
 *   <li>写操作需登录，权限点（{@code discuss.post} / {@code discuss.moderate}）
 *       在 {@link DiscussionService} 内校验。</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/discussions")
public class DiscussionController {

    private final DiscussionService discussionService;
    private final ClazzFeatureService clazzFeatures;

    public DiscussionController(DiscussionService discussionService, ClazzFeatureService clazzFeatures) {
        this.discussionService = discussionService;
        this.clazzFeatures = clazzFeatures;
    }

    /** GET /api/discussions 公开分页列表（category / problemId / contestId / keyword / featured 过滤；sort 排序）。 */
    @GetMapping
    public ApiResult<DiscussionPageVO> list(@RequestParam(defaultValue = "1") long page,
                                            @RequestParam(defaultValue = "20") long size,
                                            @RequestParam(required = false) String category,
                                            @RequestParam(required = false) Long problemId,
                                            @RequestParam(required = false) Long contestId,
                                            @RequestParam(required = false) String keyword,
                                            @RequestParam(required = false) Boolean featured,
                                            @RequestParam(required = false, defaultValue = "latest") String sort,
                                            @RequestParam(defaultValue = "true") boolean pinnedFirst) {
        return ApiResult.ok(discussionService.list(page, size, category, problemId, contestId, keyword, featured, sort, pinnedFirst));
    }

    /** GET /api/discussions/{id} 公开详情（浏览量 +1，含回复分页列表）。 */
    @GetMapping("/{id}")
    public ApiResult<DiscussionDetailVO> get(@PathVariable Long id,
                                             @RequestParam(defaultValue = "1") long page,
                                             @RequestParam(defaultValue = "20") long size,
                                             @RequestParam(defaultValue = "false") boolean desc) {
        return ApiResult.ok(discussionService.get(id, page, size, desc));
    }

    /** POST /api/discussions 发帖（discuss.post）。 */
    @PostMapping
    public ApiResult<DiscussionDetailVO> create(@RequestBody DiscussionCreateRequest req) {
        clazzFeatures.requireCommunityWrite();
        return ApiResult.ok(discussionService.create(req));
    }

    /** PUT /api/discussions/{id} 编辑帖子（作者 或 discuss.moderate）。 */
    @PutMapping("/{id}")
    public ApiResult<DiscussionDetailVO> update(@PathVariable Long id,
                                                @RequestBody DiscussionUpdateRequest req) {
        clazzFeatures.requireCommunityWrite();
        return ApiResult.ok(discussionService.update(id, req));
    }

    /** DELETE /api/discussions/{id} 删除帖子（作者 或 discuss.moderate；软删）。 */
    @DeleteMapping("/{id}")
    public ApiResult<Void> delete(@PathVariable Long id) {
        clazzFeatures.requireCommunityWrite();
        discussionService.delete(id);
        return ApiResult.ok(null);
    }

    /** POST /api/discussions/{id}/replies 回复（discuss.post）。 */
    @PostMapping("/{id}/replies")
    public ApiResult<DiscussionReplyVO> createReply(@PathVariable Long id,
                                                    @RequestBody DiscussionReplyRequest req) {
        clazzFeatures.requireCommunityWrite();
        return ApiResult.ok(discussionService.createReply(id, req));
    }

    /** DELETE /api/discussions/{id}/replies/{rid} 删除回复（回复作者 或 discuss.moderate；软删）。 */
    @DeleteMapping("/{id}/replies/{rid}")
    public ApiResult<Void> deleteReply(@PathVariable Long id, @PathVariable Long rid) {
        clazzFeatures.requireCommunityWrite();
        discussionService.deleteReply(id, rid);
        return ApiResult.ok(null);
    }

    /** PUT /api/discussions/{id}/replies/{rid} 编辑回复（回复作者 或 discuss.moderate）。 */
    @PutMapping("/{id}/replies/{rid}")
    public ApiResult<DiscussionReplyVO> updateReply(@PathVariable Long id, @PathVariable Long rid,
                                                    @RequestBody DiscussionReplyRequest req) {
        clazzFeatures.requireCommunityWrite();
        return ApiResult.ok(discussionService.updateReply(id, rid, req));
    }

    /** POST /api/discussions/{id}/moderate 版主操作（discuss.moderate）。 */
    @PostMapping("/{id}/moderate")
    public ApiResult<DiscussionDetailVO> moderate(@PathVariable Long id,
                                                  @RequestBody DiscussionModerateRequest req) {
        return ApiResult.ok(discussionService.moderate(id, req));
    }

    // ------------------------------------------------------------------
    // 版本历史
    // ------------------------------------------------------------------

    /** GET /api/discussions/{id}/versions 帖子历史版本列表（作者或版主）。 */
    @GetMapping("/{id}/versions")
    public ApiResult<List<ContentVersionVO>> versions(@PathVariable Long id) {
        return ApiResult.ok(discussionService.versions(id));
    }

    /** GET /api/discussions/{id}/versions/{versionNo} 帖子某历史版本正文（作者或版主）。 */
    @GetMapping("/{id}/versions/{versionNo}")
    public ApiResult<ContentVersionVO> version(@PathVariable Long id, @PathVariable int versionNo) {
        return ApiResult.ok(discussionService.version(id, versionNo));
    }

    /** POST /api/discussions/{id}/versions/{versionNo}/rollback 回滚帖子（版主）。 */
    @PostMapping("/{id}/versions/{versionNo}/rollback")
    public ApiResult<DiscussionDetailVO> rollback(@PathVariable Long id, @PathVariable int versionNo) {
        clazzFeatures.requireCommunityWrite();
        return ApiResult.ok(discussionService.rollback(id, versionNo));
    }

    /** GET /api/discussions/{id}/replies/{rid}/versions 回复历史版本列表（回复作者或版主）。 */
    @GetMapping("/{id}/replies/{rid}/versions")
    public ApiResult<List<ContentVersionVO>> replyVersions(@PathVariable Long id, @PathVariable Long rid) {
        return ApiResult.ok(discussionService.replyVersions(id, rid));
    }

    /** GET /api/discussions/{id}/replies/{rid}/versions/{versionNo} 回复某历史版本正文。 */
    @GetMapping("/{id}/replies/{rid}/versions/{versionNo}")
    public ApiResult<ContentVersionVO> replyVersion(@PathVariable Long id, @PathVariable Long rid,
                                                    @PathVariable int versionNo) {
        return ApiResult.ok(discussionService.replyVersion(id, rid, versionNo));
    }

    /** POST /api/discussions/{id}/replies/{rid}/versions/{versionNo}/rollback 回滚回复（版主）。 */
    @PostMapping("/{id}/replies/{rid}/versions/{versionNo}/rollback")
    public ApiResult<DiscussionReplyVO> replyRollback(@PathVariable Long id, @PathVariable Long rid,
                                                      @PathVariable int versionNo) {
        clazzFeatures.requireCommunityWrite();
        return ApiResult.ok(discussionService.replyRollback(id, rid, versionNo));
    }
}
