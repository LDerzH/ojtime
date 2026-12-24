package com.ojtime.web.antiai.controller;

import com.ojtime.web.antiai.dto.AntiAiBroadcastPageVO;
import com.ojtime.web.antiai.dto.DecideBroadcastRequest;
import com.ojtime.web.antiai.service.AntiAiBroadcastService;
import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.common.ApiResult;
import org.springframework.web.bind.annotation.*;

/**
 * AI 作弊全班通报确认（班主任 / 管理员）。
 *
 * <p>L3 升级时系统先问班主任：要不要通报全班、要不要点名；本控制器负责列表与确认。</p>
 */
@RestController
@RequestMapping("/api/admin/anti-ai/broadcasts")
public class AntiAiBroadcastController {

    private final AntiAiBroadcastService broadcastService;

    public AntiAiBroadcastController(AntiAiBroadcastService broadcastService) {
        this.broadcastService = broadcastService;
    }

    /**
     * 通报确认列表。
     *
     * <p>班主任只能看到自己班的；管理员（antiai.view / identity.admin）看全部。</p>
     *
     * @param status all / PENDING（默认）/ SENT / DECLINED / EXPIRED
     */
    @GetMapping
    public ApiResult<AntiAiBroadcastPageVO> list(
            @RequestParam(defaultValue = "1") long page,
            @RequestParam(defaultValue = "20") long size,
            @RequestParam(defaultValue = "PENDING") String status) {
        return ApiResult.ok(broadcastService.list(AuthUtils.requireUser(), page, size, status));
    }

    /** 确认是否通报全班、是否点名。 */
    @PostMapping("/{id}/decide")
    public ApiResult<Void> decide(@PathVariable Long id, @RequestBody(required = false) DecideBroadcastRequest req) {
        boolean broadcast = req != null && Boolean.TRUE.equals(req.getBroadcast());
        boolean showName = req != null && Boolean.TRUE.equals(req.getShowName());
        broadcastService.decide(id, AuthUtils.requireUser(), broadcast, showName);
        return ApiResult.ok(null);
    }
}
