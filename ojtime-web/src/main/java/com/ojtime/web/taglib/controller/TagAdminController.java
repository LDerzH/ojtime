package com.ojtime.web.taglib.controller;

import com.ojtime.web.admin.TagService;
import com.ojtime.web.common.ApiResult;
import com.ojtime.web.taglib.dto.AliasRequest;
import com.ojtime.web.taglib.dto.TagAdminVO;
import com.ojtime.web.taglib.dto.TagImportResult;
import com.ojtime.web.taglib.dto.TagSearchHit;
import com.ojtime.web.taglib.dto.TagUpsertRequest;
import com.ojtime.web.taglib.dto.TaggedProblemVO;
import com.ojtime.web.taglib.service.TagAdminService;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 标签库管理接口（后台页 {@code /admin/tags}）。
 *
 * <p>挂 {@code /api/admin/tags/**}：读需 {@code problem.tag}（教师起），
 * 写需 {@code problem.tag.manage}（管理员），由 {@link TagAdminService} 内校验。</p>
 *
 * <p>路由清单：</p>
 * <ul>
 *   <li>{@code GET    /api/admin/tags?dimension=&parentId=&keyword=&tree=} 标签列表 / 树</li>
 *   <li>{@code GET    /api/admin/tags/categories} 维度白名单 + 计数（兼容旧接口）</li>
 *   <li>{@code GET    /api/admin/tags/search?q=} 按名/别名搜索</li>
 *   <li>{@code POST   /api/admin/tags} 新建标签</li>
 *   <li>{@code PUT    /api/admin/tags/{id}} 编辑标签</li>
 *   <li>{@code DELETE /api/admin/tags/{id}} 删除标签（仅叶子且无引用）</li>
 *   <li>{@code POST   /api/admin/tags/{id}/aliases} 新增别名</li>
 *   <li>{@code DELETE /api/admin/tags/{id}/aliases/{alias}} 删除别名</li>
 *   <li>{@code GET    /api/admin/tags/{id}/problems} 该标签下挂的题目</li>
 *   <li>{@code POST   /api/admin/tags/problems/{pid}/tags} 给题目挂标签</li>
 *   <li>{@code DELETE /api/admin/tags/problems/{pid}/tags/{tagId}} 摘除题目标签</li>
 *   <li>{@code GET    /api/admin/tags/export} / {@code POST /api/admin/tags/import} 导入导出</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/admin/tags")
public class TagAdminController {

    private final TagAdminService service;
    private final TagService tagService;

    public TagAdminController(TagAdminService service, TagService tagService) {
        this.service = service;
        this.tagService = tagService;
    }

    /** GET /api/admin/tags 标签列表；{@code tree=true} 返回维度树。 */
    @GetMapping
    public ApiResult<List<TagAdminVO>> list(@RequestParam(required = false) String dimension,
                                            @RequestParam(required = false) Long parentId,
                                            @RequestParam(required = false) String keyword,
                                            @RequestParam(defaultValue = "false") boolean tree) {
        return ApiResult.ok(tree ? service.tree(dimension) : service.list(dimension, parentId, keyword));
    }

    /** GET /api/admin/tags/categories 维度白名单 + 每维度标签数。 */
    @GetMapping("/categories")
    public ApiResult<Map<String, Object>> categories() {
        return ApiResult.ok(tagService.categories());
    }

    /** GET /api/admin/tags/search?q= 按规范名 / 别名搜索。 */
    @GetMapping("/search")
    public ApiResult<List<TagSearchHit>> search(@RequestParam String q) {
        return ApiResult.ok(service.search(q));
    }

    /** GET /api/admin/tags/export 导出为标签库同构 JSON。 */
    @GetMapping("/export")
    public ApiResult<Map<String, Object>> export() {
        return ApiResult.ok(service.export());
    }

    /** POST /api/admin/tags/import 导入标签库（先校验后落库）。 */
    @PostMapping("/import")
    public ApiResult<TagImportResult> importJson(@RequestBody Map<String, Object> body) {
        return ApiResult.ok(service.importJson(body));
    }

    /** POST /api/admin/tags 新建标签。 */
    @PostMapping
    public ApiResult<TagAdminVO> create(@RequestBody TagUpsertRequest req) {
        return ApiResult.ok(service.create(req));
    }

    /** PUT /api/admin/tags/{id} 编辑标签。 */
    @PutMapping("/{id}")
    public ApiResult<TagAdminVO> update(@PathVariable Long id, @RequestBody TagUpsertRequest req) {
        return ApiResult.ok(service.update(id, req));
    }

    /** DELETE /api/admin/tags/{id} 删除标签。 */
    @DeleteMapping("/{id}")
    public ApiResult<Void> delete(@PathVariable Long id) {
        service.delete(id);
        return ApiResult.ok(null);
    }

    /** POST /api/admin/tags/{id}/aliases 新增别名。 */
    @PostMapping("/{id}/aliases")
    public ApiResult<TagAdminVO> addAlias(@PathVariable Long id, @RequestBody AliasRequest req) {
        return ApiResult.ok(service.addAlias(id, req));
    }

    /** DELETE /api/admin/tags/{id}/aliases/{alias} 删除别名。 */
    @DeleteMapping("/{id}/aliases/{alias}")
    public ApiResult<Integer> removeAlias(@PathVariable Long id, @PathVariable String alias) {
        return ApiResult.ok(service.removeAlias(id, alias));
    }

    /** GET /api/admin/tags/{id}/problems 该标签下挂的题目。 */
    @GetMapping("/{id}/problems")
    public ApiResult<List<TaggedProblemVO>> problems(@PathVariable Long id,
                                                     @RequestParam(defaultValue = "false") boolean includeDeleted) {
        return ApiResult.ok(service.problemsOfTag(id, includeDeleted));
    }

    /** POST /api/admin/tags/problems/{pid}/tags 给题目挂标签（body: {"tagIds":[1,2]}）。 */
    @PostMapping("/problems/{pid}/tags")
    public ApiResult<Integer> attach(@PathVariable Long pid, @RequestBody Map<String, List<Long>> body) {
        List<Long> ids = body == null ? List.of() : body.get("tagIds");
        return ApiResult.ok(service.attach(pid, ids));
    }

    /** DELETE /api/admin/tags/problems/{pid}/tags/{tagId} 摘除题目标签。 */
    @DeleteMapping("/problems/{pid}/tags/{tagId}")
    public ApiResult<Integer> detach(@PathVariable Long pid, @PathVariable Long tagId) {
        return ApiResult.ok(service.detach(pid, tagId));
    }
}
