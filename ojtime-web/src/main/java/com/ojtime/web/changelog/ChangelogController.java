package com.ojtime.web.changelog;

import com.ojtime.web.common.ApiResult;
import com.ojtime.web.changelog.dto.ChangelogVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 更新日志公开（登录可见）接口。
 *
 * <p>挂在 {@code /api/changelogs} 下；列表登录可见，按发布日期倒序。</p>
 */
@RestController
@RequestMapping("/api/changelogs")
public class ChangelogController {

    private final ChangelogService changelogService;

    public ChangelogController(ChangelogService changelogService) {
        this.changelogService = changelogService;
    }

    /** GET /api/changelogs 列表（登录可见；按 releasedAt DESC、id DESC）。 */
    @GetMapping
    public ApiResult<List<ChangelogVO>> list() {
        return ApiResult.ok(changelogService.listAll());
    }
}
