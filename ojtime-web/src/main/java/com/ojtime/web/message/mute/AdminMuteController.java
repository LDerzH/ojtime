package com.ojtime.web.message.mute;

import com.ojtime.web.common.ApiResult;
import com.ojtime.web.message.mute.dto.MuteApplyRequest;
import com.ojtime.web.message.mute.dto.MuteBatchRequest;
import com.ojtime.web.message.mute.dto.MuteBatchResultVO;
import com.ojtime.web.message.mute.dto.MutePageVO;
import com.ojtime.web.message.mute.dto.MuteRowVO;
import com.ojtime.web.message.mute.dto.MuteUserPageVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.util.List;
import java.util.Set;

/**
 * 禁言管理接口（阶段99；阶段「禁言页改全用户列表」扩展）。
 *
 * <p>挂在 {@code /api/admin/**} 下：SecurityConfig 已限制为「已登录 + 任意管理类权限点」；
 * 各方法内部再校验管理员专属权限点（{@code mute.apply} / {@code mute.lift}）。</p>
 */
@RestController
@RequestMapping("/api/admin/mute")
public class AdminMuteController {

    private final MuteService muteService;

    public AdminMuteController(MuteService muteService) {
        this.muteService = muteService;
    }

    /** POST /api/admin/mute 禁言用户（mute.apply）。 */
    @PostMapping
    public ApiResult<MuteRowVO> apply(@RequestBody MuteApplyRequest req) {
        Long uid = req == null ? null : req.getUid();
        Set<String> scopes = MuteScope.normalize(req == null ? null : req.getScope());
        Duration duration = null;
        if (req != null && req.getDurationSeconds() != null && req.getDurationSeconds() > 0) {
            duration = Duration.ofSeconds(req.getDurationSeconds());
        }
        return ApiResult.ok(muteService.apply(uid, scopes, duration, req == null ? null : req.getReason()));
    }

    /** POST /api/admin/mute/{uid}/lift 解除某用户全部生效禁言（mute.lift）。 */
    @PostMapping("/{uid}/lift")
    public ApiResult<Void> lift(@PathVariable Long uid) {
        muteService.lift(uid);
        return ApiResult.ok(null);
    }

    /** GET /api/admin/mute/list 分页列出禁言记录（activeOnly=true 只看生效）。 */
    @GetMapping("/list")
    public ApiResult<MutePageVO> list(@RequestParam(defaultValue = "true") boolean activeOnly,
                                      @RequestParam(defaultValue = "1") long page,
                                      @RequestParam(defaultValue = "20") long size) {
        return ApiResult.ok(muteService.list(activeOnly, page, size));
    }

    // ------------------------------------------------------------------
    // 全用户列表 + 批量 + 历史（阶段「禁言页改全用户列表」）
    // ------------------------------------------------------------------

    /**
     * GET /api/admin/mute/users 全用户分页（含是否禁言中 / 到期 / 范围汇总）。
     *
     * @param status  all | muted | unmuted
     * @param keyword 用户名 / 真实姓名 / UID
     *                （mute.apply 或 mute.lift）
     */
    @GetMapping("/users")
    public ApiResult<MuteUserPageVO> users(@RequestParam(defaultValue = "all") String status,
                                           @RequestParam(required = false) String keyword,
                                           @RequestParam(defaultValue = "1") long page,
                                           @RequestParam(defaultValue = "20") long size) {
        return ApiResult.ok(muteService.listUsers(status, keyword, page, size));
    }

    /**
     * POST /api/admin/mute/batch 批量禁言（mute.apply）。
     * 已在禁言中 / 不可禁言者自动跳过，返回 applied + skipped。
     */
    @PostMapping("/batch")
    public ApiResult<MuteBatchResultVO> batch(@RequestBody MuteBatchRequest req) {
        List<Long> uids = req == null ? null : req.getUids();
        List<String> scopes = req == null ? null : req.getScope();
        Duration duration = null;
        if (req != null && req.getDurationSeconds() != null && req.getDurationSeconds() > 0) {
            duration = Duration.ofSeconds(req.getDurationSeconds());
        }
        return ApiResult.ok(muteService.batchApply(uids, scopes, duration, req == null ? null : req.getReason()));
    }

    /**
     * POST /api/admin/mute/batch-lift 批量解封（mute.lift）。
     * 未处于禁言中者自动跳过，返回 applied + skipped。
     */
    @PostMapping("/batch-lift")
    public ApiResult<MuteBatchResultVO> batchLift(@RequestBody MuteBatchRequest req) {
        return ApiResult.ok(muteService.batchLift(req == null ? null : req.getUids()));
    }

    /** GET /api/admin/mute/{uid}/history 某用户全部禁言记录（含已解除）。 */
    @GetMapping("/{uid}/history")
    public ApiResult<List<MuteRowVO>> history(@PathVariable Long uid) {
        return ApiResult.ok(muteService.history(uid));
    }
}
