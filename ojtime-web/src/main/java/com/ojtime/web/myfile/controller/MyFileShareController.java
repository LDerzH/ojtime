package com.ojtime.web.myfile.controller;

import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.common.ApiResult;
import com.ojtime.web.myfile.dto.UserFileShareCreateRequest;
import com.ojtime.web.myfile.dto.UserFileShareVO;
import com.ojtime.web.myfile.service.UserFileShareService;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 「我的文件」分享接口（136，{@code /api/my-files} 下；需登录 + owner/管理员）。
 *
 * <ul>
 *   <li>{@code POST   /api/my-files/{id}/share}         生成分享链接（body 可选 {@code {expireDays}}，默认 7，0=永久）</li>
 *   <li>{@code GET    /api/my-files/{id}/shares}        该文件的分享列表</li>
 *   <li>{@code DELETE /api/my-files/shares/{shareId}}   撤销分享</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/my-files")
public class MyFileShareController {

    private final UserFileShareService shareService;

    public MyFileShareController(UserFileShareService shareService) {
        this.shareService = shareService;
    }

    /** 生成分享链接。 */
    @PostMapping("/{id}/share")
    public ApiResult<UserFileShareVO> create(@PathVariable Long id,
                                             @RequestBody(required = false) UserFileShareCreateRequest req) {
        CurrentUser cu = AuthUtils.requireUser();
        Integer days = req == null ? null : req.getExpireDays();
        return ApiResult.ok(shareService.create(id, days, cu));
    }

    /** 该文件的分享列表。 */
    @GetMapping("/{id}/shares")
    public ApiResult<List<UserFileShareVO>> list(@PathVariable Long id) {
        CurrentUser cu = AuthUtils.requireUser();
        return ApiResult.ok(shareService.listByFile(id, cu));
    }

    /** 撤销分享。 */
    @DeleteMapping("/shares/{shareId}")
    public ApiResult<Void> revoke(@PathVariable Long shareId) {
        CurrentUser cu = AuthUtils.requireUser();
        shareService.revoke(shareId, cu);
        return ApiResult.ok(null);
    }
}
