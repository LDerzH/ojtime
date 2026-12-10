package com.ojtime.web.paste.controller;

import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.common.ApiResult;
import com.ojtime.web.paste.dto.CreatePasteRequest;
import com.ojtime.web.paste.dto.PasteCreatedVO;
import com.ojtime.web.paste.dto.PastePageVO;
import com.ojtime.web.paste.dto.PasteVO;
import com.ojtime.web.paste.dto.UpdatePasteRequest;
import com.ojtime.web.paste.service.PasteService;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 云剪贴板接口（157，仿洛谷 Luogu Paste）。
 *
 * <ul>
 *   <li>{@code POST   /api/pastes}              新建（登录）→ {@code {shortId, url}}</li>
 *   <li>{@code GET    /api/pastes}              我的列表（登录，分页）</li>
 *   <li>{@code GET    /api/pastes/{shortId}}    查看单条（<b>public 匿名可读</b>；private 仅本人，否则 404）</li>
 *   <li>{@code PUT    /api/pastes/{shortId}}    编辑（登录，仅本人）</li>
 *   <li>{@code DELETE /api/pastes/{shortId}}    删除（登录，仅本人）</li>
 * </ul>
 *
 * <p>SecurityConfig 已对 {@code GET /api/pastes/*} permitAll（公开条目匿名可读），
 * 私有条目的可见性由 {@link PasteService#get} 内部判定。</p>
 */
@RestController
@RequestMapping("/api/pastes")
public class PasteController {

    private final PasteService service;

    public PasteController(PasteService service) {
        this.service = service;
    }

    /** 新建。 */
    @PostMapping
    public ApiResult<PasteCreatedVO> create(@RequestBody CreatePasteRequest req) {
        CurrentUser cu = AuthUtils.requireUser();
        return ApiResult.ok(service.create(cu.id(), req));
    }

    /** 我的列表。 */
    @GetMapping
    public ApiResult<PastePageVO> list(@RequestParam(value = "page", defaultValue = "1") long page,
                                       @RequestParam(value = "size", defaultValue = "20") long size) {
        CurrentUser cu = AuthUtils.requireUser();
        return ApiResult.ok(service.page(cu.id(), page, size));
    }

    /** 查看单条（匿名可读 public）。 */
    @GetMapping("/{shortId}")
    public ApiResult<PasteVO> get(@PathVariable String shortId) {
        CurrentUser cu = AuthUtils.currentUser();
        Long viewerId = cu == null ? null : cu.id();
        return ApiResult.ok(service.get(shortId, viewerId));
    }

    /** 编辑（仅本人）。 */
    @PutMapping("/{shortId}")
    public ApiResult<PasteVO> update(@PathVariable String shortId,
                                     @RequestBody UpdatePasteRequest req) {
        CurrentUser cu = AuthUtils.requireUser();
        return ApiResult.ok(service.update(cu.id(), shortId, req));
    }

    /** 删除（仅本人）。 */
    @DeleteMapping("/{shortId}")
    public ApiResult<Void> delete(@PathVariable String shortId) {
        CurrentUser cu = AuthUtils.requireUser();
        service.delete(cu.id(), shortId);
        return ApiResult.ok(null);
    }
}
