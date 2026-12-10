package com.ojtime.web.link;

import com.ojtime.web.common.ApiResult;
import com.ojtime.web.link.dto.FriendLinkVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 友情链接公开接口（阶段28）。
 *
 * <p>{@code GET /api/links} 公开可读（SecurityConfig 已 permitAll）；
 * 只返回 enabled=true，按 sort asc、id asc。</p>
 */
@RestController
@RequestMapping("/api/links")
public class LinkController {

    private final LinkService linkService;

    public LinkController(LinkService linkService) {
        this.linkService = linkService;
    }

    /** GET /api/links 公开列表（仅启用，sort asc、id asc）。 */
    @GetMapping
    public ApiResult<List<FriendLinkVO>> list() {
        return ApiResult.ok(linkService.listEnabled());
    }
}
