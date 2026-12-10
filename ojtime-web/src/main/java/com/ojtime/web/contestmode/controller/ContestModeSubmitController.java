package com.ojtime.web.contestmode.controller;

import com.ojtime.web.common.ApiResult;
import com.ojtime.web.contestmode.service.ContestModeSubmitService;
import com.ojtime.web.record.dto.RecordDetailVO;
import com.ojtime.web.record.dto.SubmitRequest;
import com.ojtime.web.record.service.RecordService;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;

/**
 * 比赛模式提交接口（备赛状态学生用）。
 *
 * <p>与普通提交的区别：</p>
 * <ul>
 *   <li>接收 zip 压缩包（前端将文件夹打包为 zip 上传）</li>
 *   <li>校验目录结构：{@code <用户名>/<题目编号>/<题目编号>.cpp}</li>
 *   <li>校验 freopen 文件名正确性</li>
 *   <li>校验失败直接判 0 分（不进入编译/判题）</li>
 *   <li>校验通过后提取代码走正常判题流程，并标记 contest_mode</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/contest-mode/submit")
public class ContestModeSubmitController {

    private final ContestModeSubmitService contestModeSubmitService;
    private final RecordService recordService;

    public ContestModeSubmitController(ContestModeSubmitService contestModeSubmitService,
                                       RecordService recordService) {
        this.contestModeSubmitService = contestModeSubmitService;
        this.recordService = recordService;
    }

    /**
     * 比赛模式提交：上传 zip 包。
     *
     * @param file      zip 文件
     * @param problemId 题目 id
     * @param contestId 比赛/作业 id（可选）
     * @param std       C++ 标准（可选，如 c++17）
     * @param optimize  是否开启 -O2（可选）
     */
    @PostMapping
    public ApiResult<RecordDetailVO> submit(@RequestParam("file") MultipartFile file,
                                            @RequestParam("problemId") Long problemId,
                                            @RequestParam(value = "contestId", required = false) Long contestId,
                                            @RequestParam(value = "std", required = false) String std,
                                            @RequestParam(value = "optimize", required = false) Boolean optimize) throws IOException {
        if (file.isEmpty()) {
            throw new IllegalArgumentException("请上传文件");
        }
        byte[] zipBytes = file.getBytes();

        // 校验目录结构 + freopen，提取代码
        ContestModeSubmitService.ValidationResult result =
                contestModeSubmitService.validateAndExtract(zipBytes, problemId);

        if (!result.success) {
            // 校验失败：创建一条 WA/0 分记录，注明失败原因
            RecordDetailVO failed = recordService.createContestModeFailRecord(
                    problemId, contestId, result.message);
            return ApiResult.ok(failed);
        }

        // 校验通过：走正常提交，标记 contestMode=true
        SubmitRequest req = new SubmitRequest();
        req.setProblemId(problemId);
        req.setContestId(contestId);
        req.setLanguage("cpp");
        req.setCode(result.code);
        req.setStd(std);
        req.setOptimize(optimize);
        req.setContestMode(true);

        return ApiResult.ok(recordService.submit(req));
    }
}
