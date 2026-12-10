package com.ojtime.web.problem;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.ojtime.judge.JudgeService;
import com.ojtime.web.audit.Audit;
import com.ojtime.web.config.StorageProperties;
import com.ojtime.web.problem.dto.ProblemCheckerVO;
import com.ojtime.web.problem.entity.Problem;
import com.ojtime.web.problem.entity.ProblemData;
import com.ojtime.web.problem.mapper.ProblemDataMapper;
import com.ojtime.web.problem.mapper.ProblemMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Locale;
import java.util.Set;

/**
 * 外部评分器（scorer）服务：scorer 源码上传（校验 + 编译验证 + 落盘 + 写 problem_data）、状态查询。
 *
 * <p>与 grader 配合使用（grader 负责运行选手代码产出输出，scorer 负责读 in/out/ans 打分）。
 * 存储路径：{@code <storage.root>/problem/<id>/scorer/scorer.cpp}，
 * {@code problem_data.scorer_path} 指向该相对路径、{@code checker_type=scorer}。</p>
 *
 * <p><b>安全</b>：仅允许 .cpp/.cc/.cxx 扩展名、大小上限 1MB；落盘文件名固定
 * {@code scorer.cpp}（绝不使用上传者文件名，防路径穿越）；编译验证在 isolate 沙箱内完成。</p>
 */
@Service
public class ProblemScorerService {

    private static final Logger log = LoggerFactory.getLogger(ProblemScorerService.class);

    /** scorer 源码大小上限：1MB */
    private static final long MAX_BYTES = 1024L * 1024;

    /** 允许的扩展名 */
    private static final Set<String> ALLOWED_EXT = Set.of("cpp", "cc", "cxx");

    /** 落盘文件名（固定） */
    private static final String SCORER_FILE = "scorer.cpp";

    /** 落盘子目录名 */
    private static final String SCORER_DIR = "scorer";

    private final ProblemDataMapper problemDataMapper;
    private final ProblemMapper problemMapper;
    private final StorageProperties storage;
    private final JudgeService judgeService;

    public ProblemScorerService(ProblemDataMapper problemDataMapper,
                                ProblemMapper problemMapper,
                                StorageProperties storage,
                                JudgeService judgeService) {
        this.problemDataMapper = problemDataMapper;
        this.problemMapper = problemMapper;
        this.storage = storage;
        this.judgeService = judgeService;
    }

    /** scorer 源码在 storage 内的相对路径（唯一规范出处）。 */
    public static String scorerRelativePath(Long problemId) {
        return "problem/" + problemId + "/" + SCORER_DIR + "/" + SCORER_FILE;
    }

    /** scorer 所在目录的相对路径。 */
    public static String scorerRelativeDir(Long problemId) {
        return "problem/" + problemId + "/" + SCORER_DIR;
    }

    /**
     * 上传 scorer 源码：校验扩展名/大小 → isolate 编译验证 → 落盘 → 写 problem_data。
     *
     * <p>注意：scorer 仅在 grader 类型题目下有意义；上传后该数据版本的 {@code checker_type}
     * 会被改为 {@code scorer}，判题时走 grader+scorer 流程。</p>
     */
    @Audit(action = "problem.scorer.upload", targetType = "problem", idArg = 0)
    public ProblemCheckerVO upload(Long problemId, MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("请上传 scorer 源码文件（multipart 字段名 file）");
        }
        String ext = extOf(file.getOriginalFilename());
        if (!ALLOWED_EXT.contains(ext)) {
            throw new IllegalArgumentException("仅支持 .cpp / .cc / .cxx 扩展名的 scorer 源码，收到: " + ext);
        }
        if (file.getSize() > MAX_BYTES) {
            throw new IllegalArgumentException("scorer 源码超过 1MB 上限");
        }

        String source;
        try {
            source = new String(file.getBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalArgumentException("读取 scorer 源码失败: " + e.getMessage());
        }
        if (source.isBlank()) {
            throw new IllegalArgumentException("scorer 源码不能为空");
        }

        // 编译验证（复用 checker 编译验证：都是 C++ 单文件编译）
        String compileErr = judgeService.verifyCheckerCompile(source);
        if (compileErr != null) {
            throw new IllegalArgumentException("scorer 编译失败: " + compileErr);
        }

        String relative = scorerRelativePath(problemId);
        Path abs = storage.resolve(relative);
        try {
            Files.createDirectories(abs.getParent());
            Files.writeString(abs, source, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("保存 scorer 失败: " + e.getMessage(), e);
        }

        // 更新最新 problem_data 的 checker_type / scorer_path
        ProblemData latest = loadLatestData(problemId);
        if (latest != null) {
            latest.setCheckerType("scorer");
            latest.setScorerPath(relative);
            problemDataMapper.updateById(latest);
        }

        // 若题目类型尚未设为 grader，自动设为 grader（scorer 依赖 grader 运行选手代码）
        Problem p = problemMapper.selectById(problemId);
        if (p != null && !"grader".equalsIgnoreCase(p.getType())) {
            p.setType("grader");
            problemMapper.updateById(p);
        }

        log.info("scorer 上传成功 problem={} path={} bytes={}", problemId, relative, file.getSize());
        return status(problemId);
    }

    /**
     * 从数据包内嵌的 scorer 源码保存（由 DataPackageParser 调用）。
     *
     * @param problemId 题目 id
     * @param source    scorer.cpp 字节
     */
    public void saveFromPackage(Long problemId, byte[] source) {
        if (source == null || source.length == 0) {
            throw new IllegalArgumentException("数据包内 scorer 源码为空");
        }
        if (source.length > MAX_BYTES) {
            throw new IllegalArgumentException("数据包内 scorer 源码超过 1MB 上限");
        }
        String src = new String(source, StandardCharsets.UTF_8);
        if (src.isBlank()) {
            throw new IllegalArgumentException("数据包内 scorer 源码不能为空");
        }
        // 编译验证
        String compileErr = judgeService.verifyCheckerCompile(src);
        if (compileErr != null) {
            throw new IllegalArgumentException("数据包内 scorer 编译失败: " + compileErr);
        }
        String relative = scorerRelativePath(problemId);
        Path abs = storage.resolve(relative);
        try {
            Files.createDirectories(abs.getParent());
            Files.writeString(abs, src, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("保存 scorer 失败: " + e.getMessage(), e);
        }
        log.info("数据包内嵌 scorer 已保存 problem={} path={} bytes={}",
                problemId, relative, source.length);
    }

    /** 查询 scorer 配置状态（不回传源码）。 */
    public ProblemCheckerVO status(Long problemId) {
        String relative = scorerRelativePath(problemId);
        Path abs = storage.resolve(relative);
        ProblemCheckerVO vo = new ProblemCheckerVO();
        vo.setProblemId(problemId);
        vo.setCheckerType("scorer");
        if (Files.isRegularFile(abs)) {
            vo.setConfigured(true);
            vo.setFileName(SCORER_FILE);
            vo.setSpjPath(relative);
            try {
                vo.setSizeBytes(Files.size(abs));
                vo.setUpdatedAt(OffsetDateTime.ofInstant(
                        Files.getLastModifiedTime(abs).toInstant(), ZoneOffset.UTC));
            } catch (IOException ignored) {
            }
        } else {
            vo.setConfigured(false);
        }
        return vo;
    }

    private ProblemData loadLatestData(Long problemId) {
        return problemDataMapper.selectOne(new LambdaQueryWrapper<ProblemData>()
                .eq(ProblemData::getProblemId, problemId)
                .orderByDesc(ProblemData::getVersion)
                .last("LIMIT 1"));
    }

    private static String extOf(String filename) {
        if (filename == null) {
            return "";
        }
        int dot = filename.lastIndexOf('.');
        if (dot < 0 || dot == filename.length() - 1) {
            return "";
        }
        return filename.substring(dot + 1).toLowerCase(Locale.ROOT);
    }
}
