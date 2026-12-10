package com.ojtime.web.ranking;

import com.ojtime.web.common.ApiResult;
import com.ojtime.web.ranking.dto.RankingEntryVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 排行榜接口（阶段20），公开只读（SecurityConfig 已 permitAll）。
 */
@RestController
@RequestMapping("/api/ranking")
public class RankingController {

    private final RankingService rankingService;

    public RankingController(RankingService rankingService) {
        this.rankingService = rankingService;
    }

    /**
     * GET /api/ranking?type=ac|active|coin&amp;limit=50&amp;offset=0&amp;clazzId=1
     *
     * <p>clazzId 可选：不传 = 全站榜；传 = 只统计该班级成员并班内重新排名。
     * offset 可选：分页偏移，返回的名次从 offset+1 开始连续编号（排行榜翻页用）。</p>
     */
    @GetMapping
    public ApiResult<List<RankingEntryVO>> ranking(@RequestParam(defaultValue = "ac") String type,
                                                   @RequestParam(defaultValue = "50") int limit,
                                                   @RequestParam(defaultValue = "0") int offset,
                                                   @RequestParam(required = false) Long clazzId) {
        return ApiResult.ok(rankingService.ranking(type, limit, offset, clazzId));
    }
}
