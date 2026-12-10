package com.ojtime.web.codedraft.controller;

import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.codedraft.dto.CodeDraftSaveRequest;
import com.ojtime.web.codedraft.dto.CodeDraftVO;
import com.ojtime.web.codedraft.service.CodeDraftService;
import com.ojtime.web.common.ApiResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 编程题代码草稿接口（跨设备同步）。
 *
 * <ul>
 *   <li>{@code GET /api/code-drafts/{problemId}?language=cpp} 取本人草稿</li>
 *   <li>{@code PUT /api/code-drafts/{problemId}} 保存本人草稿（body: language + code；空 code 视为清空）</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/code-drafts")
public class CodeDraftController {

    private final CodeDraftService service;

    public CodeDraftController(CodeDraftService service) {
        this.service = service;
    }

    @GetMapping("/{problemId}")
    public ApiResult<CodeDraftVO> get(@PathVariable Long problemId,
                                      @RequestParam(defaultValue = "cpp") String language) {
        CurrentUser cu = AuthUtils.requireUser();
        return ApiResult.ok(service.get(cu.id(), problemId, language));
    }

    @PutMapping("/{problemId}")
    public ApiResult<CodeDraftVO> save(@PathVariable Long problemId,
                                       @RequestBody(required = false) CodeDraftSaveRequest req) {
        CurrentUser cu = AuthUtils.requireUser();
        String lang = req == null ? "cpp" : req.getLanguage();
        String code = req == null ? null : req.getCode();
        return ApiResult.ok(service.save(cu.id(), problemId, lang, code));
    }
}
