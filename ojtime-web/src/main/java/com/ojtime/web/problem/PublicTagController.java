package com.ojtime.web.problem;

import com.ojtime.web.admin.TagService;
import com.ojtime.web.common.ApiResult;
import com.ojtime.web.taglib.dto.TagOptionVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 公开标签接口（供学生/前端题库标签筛选使用）。
 *
 * <p>复用 {@link TagService#list()}（与 {@code /api/admin/tags} 同一份查询逻辑，
 * 不重复造数据）；本路由挂在 {@code /api/tags}，权限由 SecurityConfig 的
 * {@code anyRequest().authenticated()} 保证「登录即可」，学生可正常访问。</p>
 */
@RestController
@RequestMapping("/api/tags")
public class PublicTagController {

    private final TagService tagService;

    public PublicTagController(TagService tagService) {
        this.tagService = tagService;
    }

    /** GET /api/tags 查看全部标签（登录即可）。 */
    @GetMapping
    public ApiResult<List<TagOptionVO>> list() {
        return ApiResult.ok(tagService.list());
    }
}
