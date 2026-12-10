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
 * 交互题「交互器(interactor)」服务：源码上传（校验 + 编译验证 + 落盘 + 写 problem_data）、状态查询。
 *
 * <p>与 SPJ checker 上传机制同构（复用同一套存储约定与 isolate 编译验证），
 * 差异仅在存储目录与 {@code checker_type=interactive}：
 * {@code <storage.root>/problem/<id>/interactor/interactor.cpp}，
 * {@code problem_data.spj_path} 指向该相对路径、{@code checker_type=interactive}。</p>
 *
 * <p><b>安全</b>：仅允许 .cpp/.cc/.cxx 扩展名、大小上限 1MB；落盘文件名固定
 * {@code interactor.cpp}（绝不使用上传者文件名，防路径穿越）；编译验证在 isolate 沙箱内完成。</p>
 */
@Service
public class ProblemInteractorService {

    private static final Logger log = LoggerFactory.getLogger(ProblemInteractorService.class);

    /** 交互器源码大小上限：1MB */
    private static final long MAX_BYTES = 1024L * 1024;

    /** 允许的扩展名 */
    private static final Set<String> ALLOWED_EXT = Set.of("cpp", "cc", "cxx");

    /** 落盘文件名（固定） */
    private static final String INTERACTOR_FILE = "interactor.cpp";

    private final ProblemDataMapper problemDataMapper;
    private final ProblemMapper problemMapper;
    private final StorageProperties storage;
    private final JudgeService judgeService;

    public ProblemInteractorService(ProblemDataMapper problemDataMapper,
                                    ProblemMapper problemMapper,
                                    StorageProperties storage,
                                    JudgeService judgeService) {
        this.problemDataMapper = problemDataMapper;
        this.problemMapper = problemMapper;
        this.storage = storage;
        this.judgeService = judgeService;
    }

    /** 交互器源码在 storage 内的相对路径（唯一规范出处）。 */
    public static String interactorRelativePath(Long problemId) {
        return "problem/" + problemId + "/interactor/" + INTERACTOR_FILE;
    }

    /**
     * 上传交互器源码：校验扩展名/大小 → isolate 编译验证 → 落盘 → 写 problem_data。
     */
    @Audit(action = "problem.interactor.upload", targetType = "problem", idArg = 0)
    public ProblemCheckerVO upload(Long problemId, MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("请上传交互器源码文件（multipart 字段名 file）");
        }
        String ext = extOf(file.getOriginalFilename());
        if (!ALLOWED_EXT.contains(ext)) {
            throw new IllegalArgumentException("仅支持 .cpp / .cc / .cxx 扩展名的交互器源码，收到: " + ext);
        }
        if (file.getSize() > MAX_BYTES) {
            throw new IllegalArgumentException("交互器源码超过 1MB 上限");
        }

        String source;
        try {
            source = new String(file.getBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalArgumentException("读取交互器源码失败: " + e.getMessage());
        }
        if (source.isBlank()) {
            throw new IllegalArgumentException("交互器源码不能为空");
        }

        // 服务端编译验证一次（isolate 内 g++），编译不过 → 400 回传编译错误
        String compileErr = judgeService.verifyCheckerCompile(source);
        if (compileErr != null) {
            throw new IllegalArgumentException("交互器编译失败: " + compileErr);
        }

        String relative = interactorRelativePath(problemId);
        Path abs = storage.resolve(relative);
        try {
            Files.createDirectories(abs.getParent());
            Files.writeString(abs, source, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("保存交互器失败: " + e.getMessage(), e);
        }

        // 更新最新 problem_data 的 checker_type/spj_path（若已有数据版本）
        ProblemData latest = loadLatestData(problemId);
        if (latest != null) {
            latest.setCheckerType("interactive");
            latest.setSpjPath(relative);
            problemDataMapper.updateById(latest);
        }

        log.info("交互器上传成功 problem={} path={} bytes={}", problemId, relative, file.getSize());
        return status(problemId);
    }

    /**
     * 从<b>数据包内嵌的 interactor 源码</b>保存交互器（阶段93）：与 {@link #upload} 同编译校验，
     * 并将题目 {@code type} 自动标记为 {@code interactive}（「含 interactor 则判为交互题」）。
     *
     * @param problemId 题目 id
     * @param source    数据包内 {@code interactor.cpp/.cc/.cxx} 的字节
     */
    public void saveFromPackage(Long problemId, byte[] source) {
        if (source == null || source.length == 0) {
            throw new IllegalArgumentException("数据包内交互器源码为空");
        }
        if (source.length > MAX_BYTES) {
            throw new IllegalArgumentException("数据包内交互器源码超过 1MB 上限");
        }
        String src = new String(source, StandardCharsets.UTF_8);
        if (src.isBlank()) {
            throw new IllegalArgumentException("数据包内交互器源码不能为空");
        }
        // 编译验证（isolate 内 g++），不过则 400 回传编译错误
        String compileErr = judgeService.verifyCheckerCompile(src);
        if (compileErr != null) {
            throw new IllegalArgumentException("数据包内交互器编译失败: " + compileErr);
        }
        String relative = interactorRelativePath(problemId);
        Path abs = storage.resolve(relative);
        try {
            Files.createDirectories(abs.getParent());
            Files.writeString(abs, src, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("保存交互器失败: " + e.getMessage(), e);
        }
        // 自动把题目标记为交互题（幂等）
        Problem p = problemMapper.selectById(problemId);
        if (p != null && !"interactive".equalsIgnoreCase(p.getType())) {
            p.setType("interactive");
            problemMapper.updateById(p);
        }
        log.info("数据包内嵌交互器已保存 problem={} path={} bytes={}", problemId, relative, source.length);
    }

    /** 查询交互器配置状态（不回传源码）。 */
    public ProblemCheckerVO status(Long problemId) {
        String relative = interactorRelativePath(problemId);
        Path abs = storage.resolve(relative);
        ProblemCheckerVO vo = new ProblemCheckerVO();
        vo.setProblemId(problemId);
        if (Files.isRegularFile(abs)) {
            vo.setConfigured(true);
            vo.setCheckerType("interactive");
            vo.setSpjPath(relative);
            vo.setFileName(INTERACTOR_FILE);
            try {
                vo.setSizeBytes(Files.size(abs));
                vo.setUpdatedAt(OffsetDateTime.ofInstant(
                        Files.getLastModifiedTime(abs).toInstant(), ZoneOffset.UTC));
            } catch (IOException ignored) {
                // 忽略元数据读取失败
            }
        } else {
            vo.setConfigured(false);
            vo.setCheckerType("interactive");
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
