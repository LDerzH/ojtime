package com.ojtime.web.knowledge.controller;

import com.ojtime.web.common.ApiResult;
import com.ojtime.web.knowledge.dto.KnowledgeTagVO;
import com.ojtime.web.knowledge.service.KnowledgeTreeService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 公开知识点树（登录即可，供题库 / 掌握度展示）。
 *
 * <p>与 {@code /api/tags} 同构：挂在 {@code /api} 下，走 {@code anyRequest().authenticated()}，
 * 学生可访问，但只读。</p>
 */
@RestController
@RequestMapping("/api/knowledge-tree")
public class PublicKnowledgeController {

    private final KnowledgeTreeService service;

    public PublicKnowledgeController(KnowledgeTreeService service) {
        this.service = service;
    }

    /** GET /api/knowledge-tree 知识点树（登录即可，含关联在用题数）。 */
    @GetMapping
    public ApiResult<List<KnowledgeTagVO>> tree() {
        return ApiResult.ok(service.tree(true));
    }
}
