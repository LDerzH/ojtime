package com.ojtime.web.problem;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.ojtime.judge.JudgeService;
import com.ojtime.web.audit.Audit;
import com.ojtime.web.config.StorageProperties;
import com.ojtime.web.problem.dto.ProblemCheckerVO;
import com.ojtime.web.problem.entity.ProblemData;
import com.ojtime.web.problem.mapper.ProblemDataMapper;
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
 * SPJ checker 服务：checker 源码上传（校验 + 编译验证 + 落盘 + 写 problem_data）、状态查询。
 *
 * <p>存储布局（稳定目录，与数据版本解耦）：
 * {@code <storage.root>/problem/<id>/checker/checker.cpp}。
 * {@code problem_data.spj_path} 指向该相对路径，{@code checker_type=spj}。</p>
 *
 * <p><b>安全</b>：仅允许 .cpp/.cc/.cxx 扩展名、大小上限 1MB；文件名固定写为
 * {@code checker.cpp}（绝不使用上传者提供的原始文件名，防路径穿越）；落盘目录始终
 * 由 storage.resolve 规范化拼接，限定在 storage 根内；编译验证在 isolate 沙箱内完成。</p>
 */
@Service
public class ProblemCheckerService {

    private static final Logger log = LoggerFactory.getLogger(ProblemCheckerService.class);

    /** checker 源码大小上限：1MB */
    private static final long MAX_CHECKER_BYTES = 1024L * 1024;

    /** 允许的扩展名 */
    private static final Set<String> ALLOWED_EXT = Set.of("cpp", "cc", "cxx");

    /** 落盘文件名（固定） */
    private static final String CHECKER_FILE = "checker.cpp";

    private final ProblemDataMapper problemDataMapper;
    private final StorageProperties storage;
    private final JudgeService judgeService;

    public ProblemCheckerService(ProblemDataMapper problemDataMapper,
                                 StorageProperties storage,
                                 JudgeService judgeService) {
        this.problemDataMapper = problemDataMapper;
        this.storage = storage;
        this.judgeService = judgeService;
    }

    /** checker 源码在 storage 内的相对路径（唯一规范出处）。 */
    public static String checkerRelativePath(Long problemId) {
        return "problem/" + problemId + "/checker/" + CHECKER_FILE;
    }

    /**
     * 上传 checker 源码：校验扩展名/大小 → isolate 编译验证 → 落盘 → 写 problem_data。
     *
     * @return 上传后的 checker 状态
     */
    @Audit(action = "problem.checker.upload", targetType = "problem", idArg = 0)
    public ProblemCheckerVO upload(Long problemId, MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("请上传 checker 源码文件（multipart 字段名 file）");
        }
        String ext = extOf(file.getOriginalFilename());
        if (!ALLOWED_EXT.contains(ext)) {
            throw new IllegalArgumentException("仅支持 .cpp / .cc / .cxx 扩展名的 checker 源码，收到: " + ext);
        }
        if (file.getSize() > MAX_CHECKER_BYTES) {
            throw new IllegalArgumentException("checker 源码超过 1MB 上限");
        }

        String source;
        try {
            source = new String(file.getBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalArgumentException("读取 checker 源码失败: " + e.getMessage());
        }
        if (source.isBlank()) {
            throw new IllegalArgumentException("checker 源码不能为空");
        }

        // 服务端编译验证一次（isolate 内 g++），编译不过 → 400 回传编译错误
        String compileErr = judgeService.verifyCheckerCompile(source);
        if (compileErr != null) {
            throw new IllegalArgumentException("checker 编译失败: " + compileErr);
        }

        // 落盘（固定文件名，防穿越）
        String relative = checkerRelativePath(problemId);
        Path abs = storage.resolve(relative);
        try {
            Files.createDirectories(abs.getParent());
            Files.writeString(abs, source, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("保存 checker 失败: " + e.getMessage(), e);
        }

        // 更新最新 problem_data 的 checker_type/spj_path（若已有数据版本）；
        // 若尚无数据版本，则等后续数据上传时按本文件存在性自动判定为 spj。
        ProblemData latest = loadLatestData(problemId);
        if (latest != null) {
            latest.setCheckerType("spj");
            latest.setSpjPath(relative);
            problemDataMapper.updateById(latest);
        }

        log.info("checker 上传成功 problem={} path={} bytes={}", problemId, relative, file.getSize());
        return status(problemId);
    }

    /**
     * 由数据包内嵌的 checker 源码（阶段67：zip 内含 {@code checker.cpp}）落盘并编译验证。
     *
     * <p>语义与 {@link #upload} 的落盘/编译验证一致，仅入口不是 multipart：
     * 校验大小/非空 → isolate 编译验证（testlib 风格自动带 vendored testlib.h）→ 固定名落盘。
     * 编译失败抛 {@link IllegalArgumentException}（映射 400），确保坏 checker 不会入库。</p>
     *
     * @param problemId 题目 id
     * @param source    checker 源码字节（UTF-8）
     * @return checker 相对路径（即 {@link #checkerRelativePath}）
     */
    public String saveCheckerSource(Long problemId, byte[] source) {
        if (source == null || source.length == 0) {
            throw new IllegalArgumentException("数据包内 checker 源码为空");
        }
        if (source.length > MAX_CHECKER_BYTES) {
            throw new IllegalArgumentException("checker 源码超过 1MB 上限");
        }
        String text = new String(source, StandardCharsets.UTF_8);
        if (text.isBlank()) {
            throw new IllegalArgumentException("数据包内 checker 源码为空");
        }
        String compileErr = judgeService.verifyCheckerCompile(text);
        if (compileErr != null) {
            throw new IllegalArgumentException("数据包内 checker 编译失败: " + compileErr);
        }
        String relative = checkerRelativePath(problemId);
        Path abs = storage.resolve(relative);
        try {
            Files.createDirectories(abs.getParent());
            Files.write(abs, source);
        } catch (IOException e) {
            throw new IllegalStateException("保存数据包内 checker 失败: " + e.getMessage(), e);
        }
        log.info("数据包内 checker 已保存 problem={} path={} bytes={}", problemId, relative, source.length);
        return relative;
    }

    /** 查询 checker 配置状态（不回传源码）。 */
    public ProblemCheckerVO status(Long problemId) {
        String relative = checkerRelativePath(problemId);
        Path abs = storage.resolve(relative);
        ProblemCheckerVO vo = new ProblemCheckerVO();
        vo.setProblemId(problemId);
        if (Files.isRegularFile(abs)) {
            vo.setConfigured(true);
            vo.setCheckerType("spj");
            vo.setSpjPath(relative);
            vo.setFileName(CHECKER_FILE);
            try {
                vo.setSizeBytes(Files.size(abs));
                vo.setUpdatedAt(OffsetDateTime.ofInstant(
                        Files.getLastModifiedTime(abs).toInstant(), ZoneOffset.UTC));
            } catch (IOException ignored) {
                // 文件刚存在但读元数据失败，忽略
            }
        } else {
            vo.setConfigured(false);
            vo.setCheckerType("diff");
        }
        return vo;
    }

    // ------------------------------------------------------------------
    // 内部
    // ------------------------------------------------------------------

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
