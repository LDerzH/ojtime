package com.ojtime.web.contest;

import com.ojtime.web.common.ApiResult;
import com.ojtime.web.record.dto.RejudgeResultVO;
import com.ojtime.web.record.service.RejudgeService;
import com.ojtime.web.contest.dto.AddParticipantsRequest;
import com.ojtime.web.contest.dto.ContestBannerVO;
import com.ojtime.web.contest.dto.ContestCreateRequest;
import com.ojtime.web.contest.dto.ContestDetailVO;
import com.ojtime.web.contest.dto.ContestMySubmissionsVO;
import com.ojtime.web.contest.dto.ContestPageVO;
import com.ojtime.web.contest.dto.ContestUpdateRequest;
import com.ojtime.web.contest.dto.ParticipantVO;
import com.ojtime.web.contest.dto.RankingVO;
import com.ojtime.web.contest.dto.SetRankedRequest;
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
 * 比赛/作业接口（阶段7：比赛/作业 + 榜单）。
 *
 * <p>读接口公开可读（可见性在 service 层按公开/参与者/教师管理员判定），
 * 写接口仅教师/管理员，学生调用返回 403。</p>
 */
@RestController
@RequestMapping("/api/contests")
public class ContestController {

    private final ContestService contestService;
    private final RankingService rankingService;
    private final RejudgeService rejudgeService;
    private final ContestMySubmissionService mySubmissionService;

    public ContestController(ContestService contestService, RankingService rankingService,
                             RejudgeService rejudgeService,
                             ContestMySubmissionService mySubmissionService) {
        this.contestService = contestService;
        this.rankingService = rankingService;
        this.rejudgeService = rejudgeService;
        this.mySubmissionService = mySubmissionService;
    }

    /**
     * GET /api/contests 分页列表（kind/status/keyword 筛选）。
     */
    @GetMapping
    public ApiResult<ContestPageVO> list(@RequestParam(defaultValue = "1") long page,
                                         @RequestParam(defaultValue = "20") long size,
                                         @RequestParam(required = false) String kind,
                                         @RequestParam(required = false) String status,
                                         @RequestParam(required = false) String keyword) {
        return ApiResult.ok(contestService.list(page, size, kind, status, keyword));
    }

    /**
     * GET /api/contests/banner-list 比赛横幅轮播（未开始 + 进行中，公开接口）。
     */
    @GetMapping("/banner-list")
    public ApiResult<List<ContestBannerVO>> bannerList() {
        return ApiResult.ok(contestService.listBanners());
    }

    /**
     * POST /api/contests 创建比赛/作业（教师/管理员）。
     */
    @PostMapping
    public ApiResult<ContestDetailVO> create(@RequestBody ContestCreateRequest req) {
        return ApiResult.ok(contestService.create(req));
    }

    /**
     * GET /api/contests/{id} 详情（含题目列表、参与状态）。
     */
    @GetMapping("/{id}")
    public ApiResult<ContestDetailVO> getDetail(@PathVariable Long id) {
        return ApiResult.ok(contestService.getDetail(id));
    }

    /**
     * PUT /api/contests/{id} 更新（教师仅自己的赛，管理员任意）。
     */
    @PutMapping("/{id}")
    public ApiResult<ContestDetailVO> update(@PathVariable Long id, @RequestBody ContestUpdateRequest req) {
        return ApiResult.ok(contestService.update(id, req));
    }

    /**
     * DELETE /api/contests/{id} 软删除。
     */
    @DeleteMapping("/{id}")
    public ApiResult<Void> delete(@PathVariable Long id) {
        contestService.delete(id);
        return ApiResult.ok(null);
    }

    /**
     * POST /api/contests/{id}/register 学生自主报名。
     */
    @PostMapping("/{id}/register")
    public ApiResult<Void> register(@PathVariable Long id) {
        contestService.register(id);
        return ApiResult.ok(null);
    }

    /**
     * POST /api/contests/{id}/participants 批量添加参与者（教师/管理员，owner 规则）。
     */
    @PostMapping("/{id}/participants")
    public ApiResult<List<ParticipantVO>> addParticipants(@PathVariable Long id,
                                                          @RequestBody AddParticipantsRequest req) {
        return ApiResult.ok(contestService.addParticipants(id, req == null ? null : req.getUserIds()));
    }

    /**
     * GET /api/contests/{id}/participants 参与者列表。
     */
    @GetMapping("/{id}/participants")
    public ApiResult<List<ParticipantVO>> listParticipants(@PathVariable Long id) {
        return ApiResult.ok(contestService.listParticipants(id));
    }

    /**
     * POST /api/contests/{id}/participants/{uid}/ranked 设置参赛人是否计入榜单（阶段183）。
     * 权限：比赛创建者或管理员（assertCanWrite）。body：{@code {"ranked": true|false}}。
     */
    @PostMapping("/{id}/participants/{uid}/ranked")
    public ApiResult<List<ParticipantVO>> setParticipantRanked(@PathVariable Long id,
                                                               @PathVariable Long uid,
                                                               @RequestBody(required = false) SetRankedRequest req) {
        boolean ranked = req == null || req.getRanked() == null || req.getRanked();
        return ApiResult.ok(contestService.setParticipantRanked(id, uid, ranked));
    }

    /**
     * DELETE /api/contests/{id}/participants/{uid} 踢出参赛人（阶段183）。
     * 权限：比赛创建者或管理员（assertCanWrite）。删参与记录（保留其提交）+ 写入排除名单。
     */
    @DeleteMapping("/{id}/participants/{uid}")
    public ApiResult<List<ParticipantVO>> kickParticipant(@PathVariable Long id, @PathVariable Long uid) {
        return ApiResult.ok(contestService.kickParticipant(id, uid));
    }

    /**
     * GET /api/contests/{id}/excluded-users 被踢出（排除名单）用户 id 列表（阶段184）。
     * 权限：比赛创建者或管理员（assertCanWrite）。用于批量加入时跳过被踢出成员。
     */
    @GetMapping("/{id}/excluded-users")
    public ApiResult<List<Long>> listExcludedUsers(@PathVariable Long id) {
        return ApiResult.ok(contestService.listExcludedUsers(id));
    }

    /**
     * GET /api/contests/{id}/ranking 榜单（ACM 罚时 / OI 总分）。
     */
    @GetMapping("/{id}/ranking")
    public ApiResult<RankingVO> ranking(@PathVariable Long id,
            @org.springframework.web.bind.annotation.RequestParam(required = false) Long campusId) {
        return ApiResult.ok(rankingService.ranking(id, campusId));
    }

    /**
     * GET /api/contests/{id}/my-submissions 我的提交状态（阶段180，需登录）。
     * 返回当前用户在本比赛每题的代表提交（按赛制差异化；OI 进行中盲测保护）。
     */
    @GetMapping("/{id}/my-submissions")
    public ApiResult<ContestMySubmissionsVO> mySubmissions(@PathVariable Long id) {
        return ApiResult.ok(mySubmissionService.mySubmissions(id));
    }

    /**
     * POST /api/contests/{id}/rejudge 整场重测（阶段179）。
     * 权限：比赛创建者或管理员；把本场全部非 JUDGING 提交重置为 WAITING 重新判题。
     */
    @PostMapping("/{id}/rejudge")
    public ApiResult<RejudgeResultVO> rejudge(@PathVariable Long id) {
        return ApiResult.ok(rejudgeService.rejudgeContest(id));
    }
}
