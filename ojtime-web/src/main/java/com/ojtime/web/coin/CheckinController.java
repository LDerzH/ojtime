package com.ojtime.web.coin;

import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.coin.dto.CheckinLuckBindingRequest;
import com.ojtime.web.coin.dto.CheckinResultVO;
import com.ojtime.web.coin.dto.CheckinStatusVO;
import com.ojtime.web.coin.dto.CheckinUserLuckVO;
import com.ojtime.web.common.ApiResult;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;

/**
 * 每日签到接口（阶段13）+ 站长设置特权接口。
 */
@RestController
@RequestMapping("/api/checkin")
public class CheckinController {

    private final CheckinService checkinService;
    private final CheckinLuckBindingService luckBindingService;

    public CheckinController(CheckinService checkinService,
                             CheckinLuckBindingService luckBindingService) {
        this.checkinService = checkinService;
        this.luckBindingService = luckBindingService;
    }

    /** POST /api/checkin 签到（一天一次）。 */
    @PostMapping
    public ApiResult<CheckinResultVO> checkin() {
        CurrentUser cu = AuthUtils.requireUser();
        return ApiResult.ok(checkinService.checkin(cu.id()));
    }

    /** GET /api/checkin/status 今日是否已签 + 连续天数。 */
    @GetMapping("/status")
    public ApiResult<CheckinStatusVO> status() {
        CurrentUser cu = AuthUtils.requireUser();
        return ApiResult.ok(checkinService.status(cu.id()));
    }

    // ============================================================
    // 站长设置（仅站点所有者，不入权限表、不进后台菜单）
    // ============================================================

    /**
     * GET /api/checkin/privilege/config 特权可用性（是否站点所有者）。
     * <p>仅用于前端决定是否显示「站长设置」入口，不暴露给非 owner（返回 false）。</p>
     */
    @GetMapping("/privilege/config")
    public ApiResult<PrivilegeConfigVO> privilegeConfig() {
        CurrentUser cu = AuthUtils.requireUser();
        PrivilegeConfigVO vo = new PrivilegeConfigVO();
        vo.setOwner(checkinService.isOwner(cu.id()));
        return ApiResult.ok(vo);
    }

    /**
     * POST /api/checkin/privilege/draw 站长特权：指定运势重签（覆盖今天/指定日期）。
     * <p><b>仅站点所有者（owner）可调</b>，其他用户（含其他管理员）一律 403。</p>
     */
    @PostMapping("/privilege/draw")
    public ApiResult<CheckinResultVO> privilegeDraw(@RequestBody PrivilegeDrawRequest req) {
        CurrentUser cu = AuthUtils.requireUser();
        requireOwner(cu);
        int luck = req == null || req.luck() == null ? 0 : req.luck();
        LocalDate date = null;
        if (req != null && req.date() != null && !req.date().isBlank()) {
            try {
                date = LocalDate.parse(req.date().trim());
            } catch (DateTimeParseException e) {
                throw new IllegalArgumentException("日期格式须为 yyyy-MM-dd");
            }
        }
        return ApiResult.ok(checkinService.checkinPrivilege(cu.id(), luck, date));
    }

    /** GET /api/checkin/privilege/bindings 绑定列表（可选 ?userId= 过滤）。 */
    @GetMapping("/privilege/bindings")
    public ApiResult<List<CheckinUserLuckVO>> bindings(@RequestParam(required = false) Long userId) {
        CurrentUser cu = AuthUtils.requireUser();
        requireOwner(cu);
        return ApiResult.ok(luckBindingService.list(userId));
    }

    /** POST /api/checkin/privilege/bindings 新增绑定。 */
    @PostMapping("/privilege/bindings")
    public ApiResult<CheckinUserLuckVO> createBinding(@RequestBody CheckinLuckBindingRequest req) {
        CurrentUser cu = AuthUtils.requireUser();
        requireOwner(cu);
        return ApiResult.ok(luckBindingService.create(req, cu.id()));
    }

    /** PUT /api/checkin/privilege/bindings/{id} 编辑绑定。 */
    @PutMapping("/privilege/bindings/{id}")
    public ApiResult<CheckinUserLuckVO> updateBinding(@PathVariable Long id,
                                                      @RequestBody CheckinLuckBindingRequest req) {
        CurrentUser cu = AuthUtils.requireUser();
        requireOwner(cu);
        return ApiResult.ok(luckBindingService.update(id, req, cu.id()));
    }

    /** DELETE /api/checkin/privilege/bindings/{id} 删除绑定。 */
    @DeleteMapping("/privilege/bindings/{id}")
    public ApiResult<Void> deleteBinding(@PathVariable Long id) {
        CurrentUser cu = AuthUtils.requireUser();
        requireOwner(cu);
        luckBindingService.delete(id);
        return ApiResult.ok(null);
    }

    private void requireOwner(CurrentUser cu) {
        if (!checkinService.isOwner(cu.id())) {
            throw new AccessDeniedException("无权访问");
        }
    }

    /** 特权配置视图。 */
    public static class PrivilegeConfigVO {
        private boolean owner;

        public boolean isOwner() {
            return owner;
        }

        public void setOwner(boolean owner) {
            this.owner = owner;
        }
    }

    /** 特权抽签请求体：luck 必填 0~6；date 可选（null=今天）。 */
    public record PrivilegeDrawRequest(Integer luck, String date) {
    }
}
