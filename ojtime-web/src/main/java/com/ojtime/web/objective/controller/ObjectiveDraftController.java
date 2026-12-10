package com.ojtime.web.objective.controller;

import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.common.ApiResult;
import com.ojtime.web.objective.dto.ObjectiveDraftSaveRequest;
import com.ojtime.web.objective.dto.ObjectiveDraftVO;
import com.ojtime.web.objective.service.ObjectiveDraftService;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 客观题作答草稿接口（阶段67）—— 跨设备同步。
 *
 * <p>路径放在 {@code /api/objective-drafts}（而非 {@code /api/problems/**}），
 * 因为后者对 {@code GET} 是公开可读的；草稿是本人私有数据，必须走登录闸门
 * （{@code anyRequest().authenticated()} 默认覆盖本前缀）。</p>
 *
 * <ul>
 *   <li>{@code GET    /api/objective-drafts/{problemId}} 取本人草稿</li>
 *   <li>{@code PUT    /api/objective-drafts/{problemId}} 保存本人草稿（空 answers 视为清空）</li>
 *   <li>{@code DELETE /api/objective-drafts/{problemId}} 清除本人草稿（提交成功后）</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/objective-drafts")
public class ObjectiveDraftController {

    private final ObjectiveDraftService draftService;

    public ObjectiveDraftController(ObjectiveDraftService draftService) {
        this.draftService = draftService;
    }

    /** 取本人该题草稿（未登录 → 401）。 */
    @GetMapping("/{problemId}")
    public ApiResult<ObjectiveDraftVO> get(@PathVariable Long problemId) {
        CurrentUser cu = AuthUtils.requireUser();
        return ApiResult.ok(draftService.get(cu.id(), problemId));
    }

    /** 保存本人该题草稿（空 answers / null 视为清空）。 */
    @PutMapping("/{problemId}")
    public ApiResult<ObjectiveDraftVO> save(@PathVariable Long problemId,
                                            @RequestBody(required = false) ObjectiveDraftSaveRequest req) {
        CurrentUser cu = AuthUtils.requireUser();
        return ApiResult.ok(draftService.save(cu.id(), problemId, req == null ? null : req.getAnswers()));
    }

    /** 清除本人该题草稿（提交成功 / 重置作答后调用；幂等）。 */
    @DeleteMapping("/{problemId}")
    public ApiResult<Void> clear(@PathVariable Long problemId) {
        CurrentUser cu = AuthUtils.requireUser();
        draftService.clear(cu.id(), problemId);
        return ApiResult.ok(null);
    }
}
