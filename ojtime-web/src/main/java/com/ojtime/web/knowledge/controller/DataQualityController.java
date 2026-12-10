package com.ojtime.web.knowledge.controller;

import com.ojtime.web.common.ApiResult;
import com.ojtime.web.knowledge.dto.DataQualityOverviewVO;
import com.ojtime.web.knowledge.dto.DifficultyCountRow;
import com.ojtime.web.knowledge.dto.RelevelCandidateVO;
import com.ojtime.web.knowledge.dto.RelevelRequest;
import com.ojtime.web.knowledge.service.DataQualityService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 数据健康看板接口（P1 数据地基 · D4/D11）。
 *
 * <p>读：{@code stats.view}（教师可看）。写：{@code problem.edit.any}（管理员）。</p>
 */
@RestController
@RequestMapping("/api/admin/data-quality")
public class DataQualityController {

    private final DataQualityService service;

    public DataQualityController(DataQualityService service) {
        this.service = service;
    }

    /** GET /api/admin/data-quality/overview 数据健康总览（含门禁）。 */
    @GetMapping("/overview")
    public ApiResult<DataQualityOverviewVO> overview() {
        return ApiResult.ok(service.overview());
    }

    /** GET /api/admin/data-quality/difficulty-distribution 难度分布。 */
    @GetMapping("/difficulty-distribution")
    public ApiResult<List<DifficultyCountRow>> difficultyDistribution() {
        return ApiResult.ok(service.difficultyDistribution());
    }

    /** GET /api/admin/data-quality/relevel-candidates 待重标清单。 */
    @GetMapping("/relevel-candidates")
    public ApiResult<List<RelevelCandidateVO>> relevelCandidates(
            @RequestParam(defaultValue = "false") boolean onlyChanged) {
        return ApiResult.ok(service.relevelCandidates(onlyChanged));
    }

    /** POST /api/admin/data-quality/relevel 批量重标难度（管理员）。 */
    @PostMapping("/relevel")
    public ApiResult<Integer> relevel(@RequestBody RelevelRequest req) {
        return ApiResult.ok(service.relevel(req));
    }
}
