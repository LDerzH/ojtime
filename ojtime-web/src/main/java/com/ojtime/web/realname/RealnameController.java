package com.ojtime.web.realname;

import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.common.ApiResult;
import com.ojtime.web.realname.dto.RealnameMeVO;
import com.ojtime.web.realname.dto.RealnamePendingPageVO;
import com.ojtime.web.realname.dto.RealnameReviewRequest;
import com.ojtime.web.realname.dto.RealnameSettingsVO;
import com.ojtime.web.realname.dto.RealnameSubmitRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 实名认证接口（阶段49）。
 *
 * <ul>
 *   <li>{@code GET  /api/realname/me}                我的实名状态（登录即可）</li>
 *   <li>{@code POST /api/realname/submit}            提交实名（登录即可）</li>
 *   <li>{@code GET  /api/realname/pending}           待审列表（需 realname.review）</li>
 *   <li>{@code POST /api/realname/{userId}/approve}  审核通过（需 realname.review）</li>
 *   <li>{@code POST /api/realname/{userId}/reject}   审核拒绝（需 realname.review）</li>
 *   <li>{@code GET  /api/realname/settings}          读三态角色绑定（需 realname.review 或 system.setting）</li>
 *   <li>{@code PUT  /api/realname/settings}          写三态角色绑定（同上）</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/realname")
public class RealnameController {

    private final RealnameService realnameService;

    public RealnameController(RealnameService realnameService) {
        this.realnameService = realnameService;
    }

    /** GET /api/realname/me 我的实名状态。 */
    @GetMapping("/me")
    public ApiResult<RealnameMeVO> me() {
        return ApiResult.ok(realnameService.me());
    }

    /** POST /api/realname/submit 提交实名认证。 */
    @PostMapping("/submit")
    public ApiResult<RealnameMeVO> submit(@RequestBody RealnameSubmitRequest req) {
        return ApiResult.ok(realnameService.submit(req));
    }

    /** GET /api/realname/pending 待审列表（需 realname.review）。 */
    @GetMapping("/pending")
    public ApiResult<RealnamePendingPageVO> pending(@RequestParam(defaultValue = "1") long page,
                                                    @RequestParam(defaultValue = "20") long size,
                                                    @RequestParam(required = false) String keyword) {
        return ApiResult.ok(realnameService.pending(page, size, keyword));
    }

    /** POST /api/realname/{userId}/approve 审核通过（可纠正姓名 / 年级 / 班级）。 */
    @PostMapping("/{userId}/approve")
    public ApiResult<RealnameMeVO> approve(@PathVariable Long userId,
                                           @RequestBody(required = false) RealnameReviewRequest req) {
        return ApiResult.ok(realnameService.approve(userId, req));
    }

    /** POST /api/realname/{userId}/fill 管理员代实名（替该用户填写并直接通过，需 realname.review）。 */
    @PostMapping("/{userId}/fill")
    public ApiResult<RealnameMeVO> fill(@PathVariable Long userId,
                                        @RequestBody RealnameReviewRequest req) {
        return ApiResult.ok(realnameService.fill(userId, req));
    }

    /** POST /api/realname/{userId}/reject 审核拒绝（带理由）。 */
    @PostMapping("/{userId}/reject")
    public ApiResult<RealnameMeVO> reject(@PathVariable Long userId,
                                          @RequestBody(required = false) RealnameReviewRequest req) {
        return ApiResult.ok(realnameService.reject(userId, req));
    }

    /** GET /api/realname/settings 读三态角色绑定（需 realname.review 或 system.setting）。 */
    @GetMapping("/settings")
    public ApiResult<RealnameSettingsVO> settings() {
        PermissionService.requireAny(PermKeys.REALNAME_REVIEW, PermKeys.SYSTEM_SETTING);
        return ApiResult.ok(realnameService.settings());
    }

    /** PUT /api/realname/settings 写三态角色绑定（需 realname.review 或 system.setting）。 */
    @PutMapping("/settings")
    public ApiResult<RealnameSettingsVO> updateSettings(@RequestBody RealnameSettingsVO req) {
        PermissionService.requireAny(PermKeys.REALNAME_REVIEW, PermKeys.SYSTEM_SETTING);
        return ApiResult.ok(realnameService.updateSettings(
                req == null ? null : req.getUnverifiedRoleId(),
                req == null ? null : req.getPendingRoleId(),
                req == null ? null : req.getApprovedRoleId()));
    }
}
