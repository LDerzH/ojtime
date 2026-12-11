package com.ojtime.web.forcenotice;

import com.ojtime.web.common.ApiResult;
import com.ojtime.web.forcenotice.dto.ForceNoticeCreateRequest;
import com.ojtime.web.forcenotice.dto.ForceNoticeVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 强制弹窗消息接口。
 *
 * <p>用户端（需登录）：</p>
 * <ul>
 *   <li>{@code GET /api/force-notices/pending} 我的待弹窗消息（未确认、未过期、定向命中）</li>
 *   <li>{@code POST /api/force-notices/{id}/ack} 确认已读</li>
 * </ul>
 *
 * <p>管理端（教师/管理员，走 {@code /api/admin/**} 鉴权）：</p>
 * <ul>
 *   <li>{@code POST /api/admin/force-notices} 发送</li>
 *   <li>{@code GET /api/admin/force-notices} 最近发送记录</li>
 * </ul>
 */
@RestController
@RequestMapping("/api")
public class ForceNoticeController {

    private final ForceNoticeService service;

    public ForceNoticeController(ForceNoticeService service) {
        this.service = service;
    }

    /** 我的待弹窗强制消息（按时间升序，先发的先弹）。 */
    @GetMapping("/force-notices/pending")
    public ApiResult<List<ForceNoticeVO>> pending() {
        return ApiResult.ok(service.pending());
    }

    /** 确认已读（幂等）。 */
    @PostMapping("/force-notices/{id}/ack")
    public ApiResult<Void> ack(@PathVariable Long id) {
        service.ack(id);
        return ApiResult.ok(null);
    }

    /** 发送强制弹窗消息（教师/管理员）。 */
    @PostMapping("/admin/force-notices")
    public ApiResult<ForceNoticeVO> create(@RequestBody ForceNoticeCreateRequest req) {
        return ApiResult.ok(service.create(req));
    }

    @GetMapping("/admin/force-notices/classes")
    public ApiResult<List<ForceNoticeService.TargetClass>> targetClasses() {
        return ApiResult.ok(service.targetClasses());
    }

    /** 最近发送记录（管理端）。 */
    @GetMapping("/admin/force-notices")
    public ApiResult<List<ForceNoticeVO>> list() {
        return ApiResult.ok(service.listRecent());
    }
}
