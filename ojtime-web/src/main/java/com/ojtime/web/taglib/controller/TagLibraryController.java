package com.ojtime.web.taglib.controller;

import com.ojtime.web.common.ApiResult;
import com.ojtime.web.taglib.dto.TagSearchHit;
import com.ojtime.web.taglib.dto.TagVO;
import com.ojtime.web.taglib.entity.Tag;
import com.ojtime.web.taglib.service.TagLibraryService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 标签库只读接口（登录即可）。挂在 {@code /api/tag-library}，与 {@code /api/knowledge-tree} 同构。
 *
 * <p>供题库筛选 / 打标选择器使用：按维度取树、按 name/别名搜索、查某题已挂标签。</p>
 */
@RestController
@RequestMapping("/api/tag-library")
public class TagLibraryController {

    private final TagLibraryService service;

    public TagLibraryController(TagLibraryService service) {
        this.service = service;
    }

    /** GET /api/tag-library?dimension=knowledge 标签树（含在用题数）。dimension 省略=全部。 */
    @GetMapping
    public ApiResult<List<TagVO>> tree(@RequestParam(required = false) String dimension,
                                       @RequestParam(defaultValue = "true") boolean withCount) {
        return ApiResult.ok(service.tree(dimension, withCount));
    }

    /** GET /api/tag-library/search?q=LCA 按规范名/别名搜索。 */
    @GetMapping("/search")
    public ApiResult<List<TagSearchHit>> search(@RequestParam String q) {
        return ApiResult.ok(service.search(q));
    }

    /** GET /api/tag-library/problems/{id} 某题已挂的标签。 */
    @GetMapping("/problems/{id}")
    public ApiResult<List<Tag>> ofProblem(@PathVariable Long id) {
        return ApiResult.ok(service.tagsOfProblem(id));
    }
}
