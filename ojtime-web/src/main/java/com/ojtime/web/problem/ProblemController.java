package com.ojtime.web.problem;

import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.common.ApiResult;
import com.ojtime.web.myfile.controller.MyFileController;
import com.ojtime.web.record.dto.RejudgeResultVO;
import com.ojtime.web.record.dto.RejudgeSelection;
import com.ojtime.web.record.dto.RejudgePreview;
import com.ojtime.web.record.service.RejudgeService;
import com.ojtime.web.problem.dto.ProblemCreateRequest;
import com.ojtime.web.problem.dto.CaseScoresRequest;
import com.ojtime.web.problem.dto.SubtaskConfigRequest;
import com.ojtime.web.problem.dto.ProblemAttachmentVO;
import com.ojtime.web.problem.dto.ProblemCheckerVO;
import com.ojtime.web.problem.dto.ProblemDataFileSaveRequest;
import com.ojtime.web.problem.dto.ProblemDataFileVO;
import com.ojtime.web.problem.dto.ProblemDataVO;
import com.ojtime.web.problem.dto.ProblemPageVO;
import com.ojtime.web.problem.dto.ProblemUpdateRequest;
import com.ojtime.web.problem.dto.RunCodeRequest;
import com.ojtime.web.problem.dto.RunCodeResultVO;
import com.ojtime.web.problem.dto.SetTagsRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.http.ResponseEntity;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;

/**
 * 题目接口（阶段4：题库管理）。
 *
 * <p>读写权限在 SecurityConfig + service 双层校验：列表/详情公开可读，
 * 写操作仅教师/管理员，学生调写接口返回 403。</p>
 */
@RestController
@RequestMapping("/api/problems")
public class ProblemController {

    private final ProblemService problemService;
    private final ProblemDataService problemDataService;
    private final ProblemCheckerService problemCheckerService;
    private final ProblemInteractorService problemInteractorService;
    private final ProblemGraderService problemGraderService;
    private final ProblemScorerService problemScorerService;
    private final RejudgeService rejudgeService;
    private final SelfRunService selfRunService;
    private final ProblemAttachmentService problemAttachmentService;

    public ProblemController(ProblemService problemService, ProblemDataService problemDataService,
                             ProblemCheckerService problemCheckerService,
                             ProblemInteractorService problemInteractorService,
                             ProblemGraderService problemGraderService,
                             ProblemScorerService problemScorerService,
                             RejudgeService rejudgeService,
                             SelfRunService selfRunService,
                             ProblemAttachmentService problemAttachmentService) {
        this.problemService = problemService;
        this.problemDataService = problemDataService;
        this.problemCheckerService = problemCheckerService;
        this.problemInteractorService = problemInteractorService;
        this.problemGraderService = problemGraderService;
        this.problemScorerService = problemScorerService;
        this.rejudgeService = rejudgeService;
        this.selfRunService = selfRunService;
        this.problemAttachmentService = problemAttachmentService;
    }

    /**
     * GET /api/problems 分页列表（keyword/difficulty/difficulties/tagId/tagIds/tagMatch/isPublic 筛选）。
     *
     * <p>{@code difficulty}（旧，单个）与 {@code difficulties}（新，多个，OR）兼容；
     * {@code tagId}（旧，单个）与 {@code tagIds}（新，多个）兼容，
     * {@code tagMatch}=OR（默认，任一命中）/ AND（全部命中）。
     *<p>{@code sort}：空/default=按题号升序；latest=按最新上传倒序。</p>
     */
    @GetMapping
    public ApiResult<ProblemPageVO> list(@RequestParam(defaultValue = "1") long page,
                                         @RequestParam(defaultValue = "20") long size,
                                         @RequestParam(required = false) String keyword,
                                         @RequestParam(required = false) Integer difficulty,
                                         @RequestParam(required = false) List<Integer> difficulties,
                                         @RequestParam(required = false) Long tagId,
                                         @RequestParam(required = false) List<Long> tagIds,
                                         @RequestParam(required = false) String tagMatch,
                                         @RequestParam(required = false) Boolean isPublic,
                                         @RequestParam(required = false) String sort,
                                         @RequestParam(defaultValue = "false") boolean dataIssues) {
        // difficulty（旧）与 difficulties（新）合并
        List<Integer> mergedDiff = new java.util.ArrayList<>();
        if (difficulties != null) {
            mergedDiff.addAll(difficulties);
        }
        if (difficulty != null && !mergedDiff.contains(difficulty)) {
            mergedDiff.add(difficulty);
        }
        // tagId（旧）与 tagIds（新）合并
        List<Long> mergedTags = new java.util.ArrayList<>();
        if (tagIds != null) {
            mergedTags.addAll(tagIds);
        }
        if (tagId != null && !mergedTags.contains(tagId)) {
            mergedTags.add(tagId);
        }
        return ApiResult.ok(problemService.list(page, size, keyword, mergedDiff, mergedTags, tagMatch, isPublic, sort, dataIssues));
    }

    /**
     * POST /api/problems 创建题目（教师/管理员）。
     */
    @PostMapping
    public ApiResult<ProblemVO> create(@RequestBody ProblemCreateRequest req) {
        return ApiResult.ok(problemService.create(req));
    }

    /**
     * GET /api/problems/{pid} 题面详情（含标签，按展示编号查）。
     *
     * <p>可选 {@code contestId}：从比赛进入详情时传入。若该比赛为 OI 赛制且仍在进行中，
     * 则不返回当前用户的 myStatus（盲测保护，避免标题旁暴露 AC/分数）。</p>
     */
    @GetMapping("/{pid}")
    public ApiResult<ProblemVO> getProblem(@PathVariable String pid,
                                          @RequestParam(required = false) Long contestId) {
        return ApiResult.ok(problemService.getProblem(pid, contestId));
    }

    /**
     * POST /api/problems/{pid}/run 自测运行（阶段59）。
     *
     * <p>给定输入跑一次代码并返回输出，<b>不落库、不计分、不算提交</b>。
     * 复用正式判题同款 isolate 沙箱与语言/编译配置：限时 5s、内存 256MB、
     * 输出上限 64KB（超出截断并标记）；同一用户同时只能有一个自测在跑（否则 429）。</p>
     */
    @PostMapping("/{pid}/run")
    public ApiResult<RunCodeResultVO> run(@PathVariable String pid, @RequestBody RunCodeRequest req) {
        return ApiResult.ok(selfRunService.run(pid, req));
    }

    /**
     * PUT /api/problems/{id} 更新题目（教师仅自己创建的题，管理员任意）。
     */
    @PutMapping("/{id}")
    public ApiResult<ProblemVO> update(@PathVariable Long id, @RequestBody ProblemUpdateRequest req) {
        return ApiResult.ok(problemService.update(id, req));
    }

    /**
     * DELETE /api/problems/{id} 软删除（deleted=true）。
     */
    @DeleteMapping("/{id}")
    public ApiResult<Void> delete(@PathVariable Long id) {
        problemService.delete(id);
        return ApiResult.ok(null);
    }

    /**
     * POST /api/problems/{id}/data 上传测试数据 zip（教师/管理员）。
     */
    @PostMapping("/{id}/data")
    public ApiResult<ProblemDataVO> uploadData(@PathVariable Long id,
                                               @RequestParam("file") MultipartFile file) {
        problemService.requireWritable(id, PermKeys.PROBLEM_DATA);
        return ApiResult.ok(problemDataService.upload(id, file));
    }

    /**
     * GET /api/problems/{id}/data 查看当前版本测试点信息（教师/管理员，不含文件内容）。
     */
    @GetMapping("/{id}/data")
    public ApiResult<ProblemDataVO> getData(@PathVariable Long id) {
        problemService.requireDataReadable(id);
        return ApiResult.ok(problemDataService.getData(id));
    }

    /**
     * GET /api/problems/{id}/data/file?name= 读取当前版本单个测试数据文件内容（教师/管理员）。
     *
     * <p>安全：文件名白名单（数字.in/out/ans）+ 仅当前版本目录 + 路径须落在该目录内；
     * 文件 > 512KB 返回截断内容（truncated=true）。</p>
     */
    @GetMapping("/{id}/data/file")
    public ApiResult<ProblemDataFileVO> getDataFile(@PathVariable Long id,
                                                   @RequestParam("name") String name) {
        problemService.requireDataReadable(id);
        return ApiResult.ok(problemDataService.readFile(id, name));
    }

    /**
     * GET /api/problems/{id}/data/download 下载当前版本全部测试数据 zip（教师/管理员）。
     *
     * <p>流式返回，不占内存；文件名：{@code <pid>-data-v<version>.zip}。</p>
     */
    @GetMapping("/{id}/data/download")
    public void downloadData(@PathVariable Long id,
                             HttpServletResponse response) throws IOException {
        problemService.requireDataDownloadable(id);
        problemDataService.downloadZip(id, response);
    }

    /**
     * GET /api/problems/{id}/data/file/download?name= 下载单个测试数据文件（教师/管理员）。
     *
     * <p>完整内容，不截断；文件名白名单 + 路径防穿越。</p>
     */
    @GetMapping("/{id}/data/file/download")
    public void downloadDataFile(@PathVariable Long id,
                                 @RequestParam("name") String name,
                                 HttpServletResponse response) throws IOException {
        problemService.requireDataDownloadable(id);
        problemDataService.downloadFile(id, name, response);
    }

    /**
     * PUT /api/problems/{id}/data/file 修改单个已存在的测试数据文件（教师/管理员，owner 规则）。
     *
     * <p>仅允许修改已存在的文件；单文件内容 <= 5MB；原子替换落盘。</p>
     */
    @PutMapping("/{id}/data/file")
    public ApiResult<ProblemDataFileVO> putDataFile(@PathVariable Long id,
                                                   @RequestBody ProblemDataFileSaveRequest req) {
        problemService.requireWritable(id, PermKeys.PROBLEM_DATA);
        return ApiResult.ok(problemDataService.writeFile(id, req));
    }

    /**
     * POST /api/problems/{id}/data/file 新增测试点文件（教师/管理员，owner 规则）。
     *
     * <p>非交互题必须保证 in/out 成对：配对文件缺失时须在 counterpartContent 中一并给出。</p>
     */
    @PostMapping("/{id}/data/file")
    public ApiResult<ProblemDataVO> createDataFile(@PathVariable Long id,
                                                  @RequestBody ProblemDataFileSaveRequest req) {
        problemService.requireWritable(id, PermKeys.PROBLEM_DATA);
        return ApiResult.ok(problemDataService.createFile(id, req));
    }

    /**
     * DELETE /api/problems/{id}/data/file?name= 删除测试点文件（成对删除，教师/管理员，owner 规则）。
     */
    @DeleteMapping("/{id}/data/file")
    public ApiResult<ProblemDataVO> deleteDataFile(@PathVariable Long id,
                                                  @RequestParam("name") String name) {
        problemService.requireWritable(id, PermKeys.PROBLEM_DATA);
        return ApiResult.ok(problemDataService.deleteFile(id, name));
    }

    /**
     * PUT /api/problems/{id}/data/case-scores 设置各测试点分数（阶段62，教师/管理员，owner 规则）。
     *
     * <p>scores 个数须等于测试点数；传 null / 空数组清空显式设置，回退默认规则。</p>
     */
    @PutMapping("/{id}/data/case-scores")
    public ApiResult<ProblemDataVO> putCaseScores(@PathVariable Long id,
                                                  @RequestBody CaseScoresRequest req) {
        problemService.requireWritable(id, PermKeys.PROBLEM_DATA);
        return ApiResult.ok(problemDataService.updateCaseScores(id, req == null ? null : req.getScores()));
    }

    /**
     * PUT /api/problems/{id}/data/subtasks 设置子任务分组（阶段66，教师/管理员，owner 规则）。
     *
     * <p>subtasks 为子任务数组（字段 {@code id/score/type/if/cases}）；传 null / 空数组清空配置，
     * 回退阶段62 默认规则。配置非法（id 重复 / 依赖成环 / 测试点重复分组等）返回 400。</p>
     */
    @PutMapping("/{id}/data/subtasks")
    public ApiResult<ProblemDataVO> putSubtasks(@PathVariable Long id,
                                                @RequestBody(required = false) SubtaskConfigRequest req) {
        problemService.requireWritable(id, PermKeys.PROBLEM_DATA);
        return ApiResult.ok(problemDataService.updateSubtasks(id, req == null ? null : req.getSubtasks()));
    }

    /**
     * POST /api/problems/{id}/checker 上传 SPJ checker 源码（教师/管理员，owner 规则）。
     */
    @PostMapping("/{id}/checker")
    public ApiResult<ProblemCheckerVO> uploadChecker(@PathVariable Long id,
                                                     @RequestParam("file") MultipartFile file) {
        problemService.requireWritable(id, PermKeys.PROBLEM_CHECKER);
        return ApiResult.ok(problemCheckerService.upload(id, file));
    }

    /**
     * GET /api/problems/{id}/checker 查看 checker 配置状态（教师/管理员，不回传源码）。
     */
    @GetMapping("/{id}/checker")
    public ApiResult<ProblemCheckerVO> getChecker(@PathVariable Long id) {
        problemService.requireStaff();
        return ApiResult.ok(problemCheckerService.status(id));
    }

    /**
     * POST /api/problems/{id}/interactor 上传交互题交互器源码（教师/管理员，owner 规则）。
     */
    @PostMapping("/{id}/interactor")
    public ApiResult<ProblemCheckerVO> uploadInteractor(@PathVariable Long id,
                                                        @RequestParam("file") MultipartFile file) {
        problemService.requireWritable(id, PermKeys.PROBLEM_CHECKER);
        return ApiResult.ok(problemInteractorService.upload(id, file));
    }

    /**
     * GET /api/problems/{id}/interactor 查看交互器配置状态（教师/管理员，不回传源码）。
     */
    @GetMapping("/{id}/interactor")
    public ApiResult<ProblemCheckerVO> getInteractor(@PathVariable Long id) {
        problemService.requireStaff();
        return ApiResult.ok(problemInteractorService.status(id));
    }

    /**
     * POST /api/problems/{id}/grader 上传函数式交互题 grader 包（教师/管理员，owner 规则）。
     * zip 包内含 *_grader.cpp 和 *.h 头文件。
     */
    @PostMapping("/{id}/grader")
    public ApiResult<ProblemCheckerVO> uploadGrader(@PathVariable Long id,
                                                    @RequestParam("file") MultipartFile file) {
        problemService.requireWritable(id, PermKeys.PROBLEM_CHECKER);
        return ApiResult.ok(problemGraderService.upload(id, file));
    }

    /**
     * GET /api/problems/{id}/grader 查看 grader 配置状态（教师/管理员，不回传源码）。
     */
    @GetMapping("/{id}/grader")
    public ApiResult<ProblemCheckerVO> getGrader(@PathVariable Long id) {
        problemService.requireStaff();
        return ApiResult.ok(problemGraderService.status(id));
    }

    /**
     * POST /api/problems/{id}/scorer 上传外部评分器（scorer）源码（教师/管理员，owner 规则）。
     * scorer 与 grader 配合使用：grader 运行选手代码产出输出，scorer 读 in/out/ans 计算得分。
     */
    @PostMapping("/{id}/scorer")
    public ApiResult<ProblemCheckerVO> uploadScorer(@PathVariable Long id,
                                                    @RequestParam("file") MultipartFile file) {
        problemService.requireWritable(id, PermKeys.PROBLEM_CHECKER);
        return ApiResult.ok(problemScorerService.upload(id, file));
    }

    /**
     * GET /api/problems/{id}/scorer 查看 scorer 配置状态（教师/管理员，不回传源码）。
     */
    @GetMapping("/{id}/scorer")
    public ApiResult<ProblemCheckerVO> getScorer(@PathVariable Long id) {
        problemService.requireStaff();
        return ApiResult.ok(problemScorerService.status(id));
    }

    /**
     * POST /api/problems/{id}/tags 设置题目标签（按 tag id 全量覆盖）。
     */
    @PostMapping("/{id}/tags")
    public ApiResult<Void> setTags(@PathVariable Long id, @RequestBody SetTagsRequest req) {
        problemService.setTags(id, req == null ? null : req.getTagIds());
        return ApiResult.ok(null);
    }

    @PostMapping("/{id}/rejudge/preview")
    public ApiResult<RejudgePreview> preview(@PathVariable Long id, @RequestBody RejudgeSelection selection) {
        return ApiResult.ok(rejudgeService.previewProblem(id, selection));
    }

    @PostMapping("/{id}/rejudge")
    public ApiResult<RejudgeResultVO> rejudge(@PathVariable Long id, @RequestBody RejudgeSelection selection) {
        return ApiResult.ok(rejudgeService.rejudgeProblem(id, selection));
    }

    // ------------------------------------------------------------------
    // 题目附件（每题可挂多个任意类型附件，供下载）
    // ------------------------------------------------------------------

    /**
     * POST /api/problems/{id}/attachments 上传附件（multipart file；需 problem.edit.own/any + owner）。
     */
    @PostMapping("/{id}/attachments")
    public ApiResult<ProblemAttachmentVO> uploadAttachment(@PathVariable Long id,
                                                          @RequestParam("file") MultipartFile file) {
        return ApiResult.ok(problemAttachmentService.upload(id, file));
    }

    /**
     * GET /api/problems/{id}/attachments 附件列表（公开；非公开题仅员工可读）。
     */
    @GetMapping("/{id}/attachments")
    public ApiResult<List<ProblemAttachmentVO>> listAttachments(@PathVariable Long id) {
        return ApiResult.ok(problemAttachmentService.list(id));
    }

    /**
     * DELETE /api/problems/{id}/attachments/{aid} 删除附件（需 problem.edit.own/any + owner）。
     */
    @DeleteMapping("/{id}/attachments/{aid}")
    public ApiResult<Void> deleteAttachment(@PathVariable Long id, @PathVariable Long aid) {
        problemAttachmentService.delete(id, aid);
        return ApiResult.ok(null);
    }

    /**
     * GET /api/problems/{id}/attachments/{aid}/download 下载附件（与题面可见性一致）。
     */
    @GetMapping("/{id}/attachments/{aid}/download")
    public ResponseEntity<byte[]> downloadAttachment(@PathVariable Long id, @PathVariable Long aid) {
        ProblemAttachmentService.AttachmentDownload d = problemAttachmentService.download(id, aid);
        return MyFileController.binaryResponse(d.filename(), d.bytes(), d.mime());
    }

    /**
     * GET /api/problems/{id}/attachments/{aid}/text 在线读取文本附件（供 Arena 只读 down/ 目录免切屏预览）。
     */
    @GetMapping("/{id}/attachments/{aid}/text")
    public ApiResult<ProblemAttachmentService.AttachmentText> readAttachmentText(@PathVariable Long id, @PathVariable Long aid) {
        return ApiResult.ok(problemAttachmentService.readText(id, aid));
    }
}
