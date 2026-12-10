package com.ojtime.web.knowledge.controller;

import com.ojtime.web.common.ApiResult;
import com.ojtime.web.knowledge.dto.KnowledgeImpactVO;
import com.ojtime.web.knowledge.dto.KnowledgeTagUpsertRequest;
import com.ojtime.web.knowledge.dto.KnowledgeTagVO;
import com.ojtime.web.knowledge.dto.PrerequisiteRequest;
import com.ojtime.web.knowledge.entity.KnowledgePrerequisite;
import com.ojtime.web.knowledge.entity.KnowledgeTag;
import com.ojtime.web.knowledge.service.KnowledgeTreeService;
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

/**
 * 知识点树管理接口（P1 数据地基 · D3）。
 *
 * <p>挂在 {@code /api/admin/**}，URL 级闸门已保证「已登录 + 任意管理类权限点」。
 * 写操作在 service 层再校验 {@code problem.tag.manage}（管理员专属）。</p>
 */
@RestController
@RequestMapping("/api/admin/knowledge")
public class KnowledgeController {

    private final KnowledgeTreeService service;

    public KnowledgeController(KnowledgeTreeService service) {
        this.service = service;
    }

    /** GET /api/admin/knowledge/tree 知识点树（含关联在用题数）。 */
    @GetMapping("/tree")
    public ApiResult<List<KnowledgeTagVO>> tree(@RequestParam(defaultValue = "true") boolean withCount) {
        return ApiResult.ok(service.tree(withCount));
    }

    /** GET /api/admin/knowledge/impact 迁移影响 / 覆盖率快照。 */
    @GetMapping("/impact")
    public ApiResult<KnowledgeImpactVO> impact() {
        return ApiResult.ok(service.impact());
    }

    /** GET /api/admin/knowledge/prerequisites 全部前置关系。 */
    @GetMapping("/prerequisites")
    public ApiResult<List<KnowledgePrerequisite>> prerequisites() {
        return ApiResult.ok(service.listPrerequisites());
    }

    /** POST /api/admin/knowledge 新建知识点节点（管理员）。 */
    @PostMapping
    public ApiResult<KnowledgeTag> create(@RequestBody KnowledgeTagUpsertRequest req) {
        return ApiResult.ok(service.create(req));
    }

    /** PUT /api/admin/knowledge/{id} 更新知识点节点（管理员）。 */
    @PutMapping("/{id}")
    public ApiResult<KnowledgeTag> update(@PathVariable Long id,
                                          @RequestBody KnowledgeTagUpsertRequest req) {
        return ApiResult.ok(service.update(id, req));
    }

    /** DELETE /api/admin/knowledge/{id} 删除知识点节点（软删，管理员）。 */
    @DeleteMapping("/{id}")
    public ApiResult<Void> delete(@PathVariable Long id) {
        service.delete(id);
        return ApiResult.ok(null);
    }

    /** POST /api/admin/knowledge/prerequisites 新增前置关系（管理员）。 */
    @PostMapping("/prerequisites")
    public ApiResult<Void> addPrerequisite(@RequestBody PrerequisiteRequest req) {
        service.addPrerequisite(req);
        return ApiResult.ok(null);
    }

    /** DELETE /api/admin/knowledge/prerequisites 删除前置关系（管理员）。 */
    @DeleteMapping("/prerequisites")
    public ApiResult<Void> removePrerequisite(@RequestParam Long tagId,
                                              @RequestParam Long prerequisiteTagId) {
        service.removePrerequisite(tagId, prerequisiteTagId);
        return ApiResult.ok(null);
    }
}
