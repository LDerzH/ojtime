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
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * 函数式交互题「grader（评分器）」服务：grader 源码 + 头文件上传（校验 + 落盘 + 写 problem_data）、状态查询。
 *
 * <p>与 SPJ checker / 交互题 interactor 上传机制同构（复用同一套存储约定与 isolate 编译验证），
 * 差异在存储目录与 {@code checker_type=grader}：
 * {@code <storage.root>/problem/<id>/grader/} 目录下存放 grader.cpp 与所有 .h 头文件，
 * {@code problem_data.spj_path} 指向 grader.cpp 的相对路径、{@code checker_type=grader}。</p>
 *
 * <p><b>安全</b>：grader 源码仅允许 .cpp/.cc/.cxx 扩展名、大小上限 1MB；
 * 头文件仅允许 .h/.hpp/.hxx、单文件 1MB、总上限 5MB；
 * 落盘文件名保留上传原名（但做路径穿越校验，拒绝含 .. / 绝对路径 / 反斜杠的文件名）。</p>
 */
@Service
public class ProblemGraderService {

    private static final Logger log = LoggerFactory.getLogger(ProblemGraderService.class);

    /** grader 源码大小上限：1MB */
    private static final long MAX_GRADER_BYTES = 1024L * 1024;

    /** 单个头文件大小上限：1MB */
    private static final long MAX_HEADER_BYTES = 1024L * 1024;

    /** 头文件总大小上限：5MB */
    private static final long MAX_HEADERS_TOTAL_BYTES = 5L * 1024 * 1024;

    /** 允许的 grader 源码扩展名 */
    private static final Set<String> ALLOWED_GRADER_EXT = Set.of("cpp", "cc", "cxx");

    /** 允许的头文件扩展名 */
    private static final Set<String> ALLOWED_HEADER_EXT = Set.of("h", "hpp", "hxx");

    /** 落盘子目录名 */
    private static final String GRADER_DIR = "grader";

    private final ProblemDataMapper problemDataMapper;
    private final ProblemMapper problemMapper;
    private final StorageProperties storage;
    private final JudgeService judgeService;

    public ProblemGraderService(ProblemDataMapper problemDataMapper,
                                ProblemMapper problemMapper,
                                StorageProperties storage,
                                JudgeService judgeService) {
        this.problemDataMapper = problemDataMapper;
        this.problemMapper = problemMapper;
        this.storage = storage;
        this.judgeService = judgeService;
    }

    /** grader 源码在 storage 内的目录相对路径（唯一规范出处）。 */
    public static String graderRelativeDir(Long problemId) {
        return "problem/" + problemId + "/" + GRADER_DIR;
    }

    /**
     * 上传 grader 源码 zip 包（含 grader.cpp + 头文件）。
     *
     * <p>zip 内容约定：根目录或一层子目录内有 {@code *_grader.cpp}（或 {@code grader.cpp}）
     * 以及若干 {@code *.h} 头文件。解压后全部平铺到 {@code problem/<id>/grader/} 目录。</p>
     *
     * @param problemId 题目 id
     * @param file      zip 包
     * @return 配置状态
     */
    @Audit(action = "problem.grader.upload", targetType = "problem", idArg = 0)
    public ProblemCheckerVO upload(Long problemId, MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("请上传 grader 压缩包（multipart 字段名 file）");
        }
        String originalName = file.getOriginalFilename();
        if (originalName == null || !originalName.toLowerCase(Locale.ROOT).endsWith(".zip")) {
            throw new IllegalArgumentException("仅支持 .zip 压缩包（内含 *_grader.cpp 和 *.h 头文件）");
        }
        if (file.getSize() > 10L * 1024 * 1024) {
            throw new IllegalArgumentException("grader 压缩包超过 10MB 上限");
        }

        // 解析 zip，提取 grader 源码和头文件
        byte[] graderSource = null;
        String graderFileName = null;
        List<HeaderFile> headers = new ArrayList<>();
        long totalHeaderBytes = 0;

        try (ZipInputStream zis = new ZipInputStream(file.getInputStream())) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                if (entry.isDirectory()) {
                    continue;
                }
                String name = entry.getName();
                if (shouldIgnoreEntry(name)) {
                    continue;
                }
                String basename = basenameOf(name);
                String ext = extOf(basename).toLowerCase(Locale.ROOT);

                if (ALLOWED_GRADER_EXT.contains(ext)) {
                    // grader 源码：文件名含 grader 或 直接叫 grader.*
                    if (basename.toLowerCase(Locale.ROOT).contains("grader")) {
                        if (graderSource != null) {
                            throw new IllegalArgumentException("zip 中存在多个 grader 源文件，请只保留一个 *_grader.cpp");
                        }
                        byte[] data = zis.readAllBytes();
                        if (data.length > MAX_GRADER_BYTES) {
                            throw new IllegalArgumentException("grader 源码超过 1MB 上限: " + basename);
                        }
                        graderSource = data;
                        graderFileName = basename;
                    }
                    // 非 grader 的 .cpp 文件忽略（可能是标程等）
                } else if (ALLOWED_HEADER_EXT.contains(ext)) {
                    // 头文件
                    byte[] data = zis.readAllBytes();
                    if (data.length > MAX_HEADER_BYTES) {
                        throw new IllegalArgumentException("头文件超过 1MB 上限: " + basename);
                    }
                    totalHeaderBytes += data.length;
                    if (totalHeaderBytes > MAX_HEADERS_TOTAL_BYTES) {
                        throw new IllegalArgumentException("所有头文件合计超过 5MB 上限");
                    }
                    headers.add(new HeaderFile(basename, data));
                }
                // 其他文件（.in/.out 等）静默忽略，由数据包接口处理
            }
        } catch (IOException e) {
            throw new IllegalArgumentException("读取 zip 失败: " + e.getMessage());
        }

        if (graderSource == null) {
            throw new IllegalArgumentException("zip 中未找到 grader 源码（需包含 *_grader.cpp）");
        }

        // 编译验证：把 grader + 所有头文件写进临时目录，调用 isolate 编译
        String compileErr = verifyGraderCompile(new String(graderSource, StandardCharsets.UTF_8), headers);
        if (compileErr != null) {
            throw new IllegalArgumentException("grader 编译失败: " + compileErr);
        }

        // 落盘
        String dirRel = graderRelativeDir(problemId);
        Path dirAbs = storage.resolve(dirRel);
        try {
            Files.createDirectories(dirAbs);
            // 清空旧文件（先删再写，保证干净）
            try (var stream = Files.list(dirAbs)) {
                for (Path p : stream.toList()) {
                    if (Files.isRegularFile(p)) {
                        Files.deleteIfExists(p);
                    }
                }
            }
            Files.write(dirAbs.resolve(graderFileName), graderSource);
            for (HeaderFile hf : headers) {
                Files.write(dirAbs.resolve(hf.name), hf.content);
            }
        } catch (IOException e) {
            throw new IllegalStateException("保存 grader 失败: " + e.getMessage(), e);
        }

        String graderRelPath = dirRel + "/" + graderFileName;

        // 更新最新 problem_data 的 checker_type/spj_path
        ProblemData latest = loadLatestData(problemId);
        if (latest != null) {
            latest.setCheckerType("grader");
            latest.setSpjPath(graderRelPath);
            problemDataMapper.updateById(latest);
        }

        // 自动把题目标记为 grader 类型（幂等）
        Problem p = problemMapper.selectById(problemId);
        if (p != null && !"grader".equalsIgnoreCase(p.getType())) {
            p.setType("grader");
            problemMapper.updateById(p);
        }

        log.info("grader 上传成功 problem={} file={} headers={}", problemId, graderFileName, headers.size());
        return status(problemId);
    }

    /**
     * 从数据包内嵌的 grader 源码 + 头文件保存（由 DataPackageParser 调用）。
     *
     * @param problemId    题目 id
     * @param graderSource grader.cpp 字节
     * @param graderName   grader 文件名
     * @param headers      头文件列表（name + bytes）
     */
    public void saveFromPackage(Long problemId, byte[] graderSource, String graderName,
                                List<DataPackageParser.HeaderFile> headers) {
        if (graderSource == null || graderSource.length == 0) {
            throw new IllegalArgumentException("grader 源码为空");
        }
        if (graderSource.length > MAX_GRADER_BYTES) {
            throw new IllegalArgumentException("grader 源码超过 1MB 上限");
        }

        // 编译验证
        String src = new String(graderSource, StandardCharsets.UTF_8);
        List<HeaderFile> headerList = new ArrayList<>();
        long totalHeaderBytes = 0;
        if (headers != null) {
            for (var hf : headers) {
                if (hf.content().length > MAX_HEADER_BYTES) {
                    throw new IllegalArgumentException("头文件超过 1MB 上限: " + hf.name());
                }
                totalHeaderBytes += hf.content().length;
                if (totalHeaderBytes > MAX_HEADERS_TOTAL_BYTES) {
                    throw new IllegalArgumentException("所有头文件合计超过 5MB 上限");
                }
                headerList.add(new HeaderFile(hf.name(), hf.content()));
            }
        }
        String compileErr = verifyGraderCompile(src, headerList);
        if (compileErr != null) {
            throw new IllegalArgumentException("grader 编译失败: " + compileErr);
        }

        // 落盘
        String dirRel = graderRelativeDir(problemId);
        Path dirAbs = storage.resolve(dirRel);
        try {
            Files.createDirectories(dirAbs);
            // 清空旧文件
            try (var stream = Files.list(dirAbs)) {
                for (Path p : stream.toList()) {
                    if (Files.isRegularFile(p)) {
                        Files.deleteIfExists(p);
                    }
                }
            }
            Files.write(dirAbs.resolve(graderName), graderSource);
            for (HeaderFile hf : headerList) {
                Files.write(dirAbs.resolve(hf.name), hf.content);
            }
        } catch (IOException e) {
            throw new IllegalStateException("保存 grader 失败: " + e.getMessage(), e);
        }

        String graderRelPath = dirRel + "/" + graderName;

        // 更新 problem_data
        ProblemData latest = loadLatestData(problemId);
        if (latest != null) {
            latest.setCheckerType("grader");
            latest.setSpjPath(graderRelPath);
            problemDataMapper.updateById(latest);
        }

        // 自动标记题目类型
        Problem p = problemMapper.selectById(problemId);
        if (p != null && !"grader".equalsIgnoreCase(p.getType())) {
            p.setType("grader");
            problemMapper.updateById(p);
        }

        log.info("数据包内嵌 grader 已保存 problem={} file={} headers={}",
                problemId, graderName, headerList.size());
    }

    /** 查询 grader 配置状态（不回传源码）。 */
    public ProblemCheckerVO status(Long problemId) {
        String dirRel = graderRelativeDir(problemId);
        Path dirAbs = storage.resolve(dirRel);
        ProblemCheckerVO vo = new ProblemCheckerVO();
        vo.setProblemId(problemId);
        vo.setCheckerType("grader");

        if (Files.isDirectory(dirAbs)) {
            // 找 grader 源码文件
            String graderFile = null;
            long totalSize = 0;
            int headerCount = 0;
            try (var stream = Files.list(dirAbs)) {
                for (Path p : stream.toList()) {
                    if (!Files.isRegularFile(p)) continue;
                    String name = p.getFileName().toString();
                    totalSize += Files.size(p);
                    String ext = extOf(name).toLowerCase(Locale.ROOT);
                    if (ALLOWED_GRADER_EXT.contains(ext) && name.toLowerCase(Locale.ROOT).contains("grader")) {
                        graderFile = name;
                        vo.setUpdatedAt(OffsetDateTime.ofInstant(
                                Files.getLastModifiedTime(p).toInstant(), ZoneOffset.UTC));
                    } else if (ALLOWED_HEADER_EXT.contains(ext)) {
                        headerCount++;
                    }
                }
            } catch (IOException ignored) {}

            if (graderFile != null) {
                vo.setConfigured(true);
                vo.setFileName(graderFile + "（+" + headerCount + " 个头文件）");
                vo.setSizeBytes(totalSize);
                vo.setSpjPath(dirRel + "/" + graderFile);
            } else {
                vo.setConfigured(false);
            }
        } else {
            vo.setConfigured(false);
        }
        return vo;
    }

    // ------------------------------------------------------------------
    // 内部
    // ------------------------------------------------------------------

    /** 头文件（内部数据类） */
    private static class HeaderFile {
        final String name;
        final byte[] content;

        HeaderFile(String name, byte[] content) {
            this.name = name;
            this.content = content;
        }
    }

    /**
     * 编译验证 grader：在 isolate 内把 grader + 头文件放一起，用 g++ -c 语法检查。
     * 返回 null 表示通过，否则返回错误信息。
     * <p>注意：g++ -c 只编译不链接，能验证 grader 自身语法与头文件声明是否匹配，
     * 但不能验证选手函数实现（链接阶段才需要）。</p>
     */
    private String verifyGraderCompile(String graderSource, List<HeaderFile> headers) {
        // 复用 checker 编译验证的隔离 box（高位 box 10000），grader 用 10001 避免冲突
        int box = 10001;
        Path metaDir = null;
        boolean inited = false;
        try {
            metaDir = Files.createTempDirectory("ojtime-grader-check-");
            Path boxDir = Path.of("/var/local/lib/isolate", String.valueOf(box), "box");

            // init
            Process initPb = new ProcessBuilder("sudo", "-n", "/usr/local/bin/isolate",
                    "--cg", "--init", "-b", String.valueOf(box)).start();
            initPb.waitFor();
            inited = true;

            // 写 grader 源码
            Path graderTmp = metaDir.resolve("grader_test.cpp");
            Files.writeString(graderTmp, graderSource, StandardCharsets.UTF_8);
            new ProcessBuilder("sudo", "-n", "cp", graderTmp.toString(),
                    boxDir.resolve("grader_test.cpp").toString()).start().waitFor();

            // 写头文件
            if (headers != null) {
                for (HeaderFile hf : headers) {
                    Path hTmp = metaDir.resolve(hf.name);
                    Files.write(hTmp, hf.content);
                    new ProcessBuilder("sudo", "-n", "cp", hTmp.toString(),
                            boxDir.resolve(hf.name).toString()).start().waitFor();
                }
            }

            // g++ -c 编译验证
            Path metaFile = metaDir.resolve("grader-compile.meta");
            ProcessBuilder pb = new ProcessBuilder(
                    "sudo", "-n", "/usr/local/bin/isolate",
                    "-b", String.valueOf(box), "--cg",
                    "--env=PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin",
                    "--run",
                    "--time=10", "--wall-time=20",
                    "--mem=524288", "--cg-mem=524288",
                    "--processes=32",
                    "--stderr=compile.err",
                    "--meta=" + metaFile,
                    "--", "/usr/bin/g++", "-c", "grader_test.cpp", "-o", "/dev/null", "-O2");
            pb.start().waitFor();

            // 读 meta
            String metaStr;
            try {
                Process cat = new ProcessBuilder("sudo", "-n", "cat", metaFile.toString()).start();
                metaStr = new String(cat.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
                cat.waitFor();
            } catch (Exception e) {
                return "读取编译 meta 失败: " + e.getMessage();
            }

            // 简单解析 meta 的 status 和 exitcode
            String status = "";
            int exitCode = -1;
            for (String line : metaStr.split("\n")) {
                if (line.startsWith("status:")) {
                    status = line.substring("status:".length()).trim();
                } else if (line.startsWith("exitcode:")) {
                    try { exitCode = Integer.parseInt(line.substring("exitcode:".length()).trim()); }
                    catch (NumberFormatException ignored) {}
                }
            }

            if (status.isEmpty() && exitCode == 0) {
                return null; // 编译通过
            }

            // 读编译错误
            try {
                Process cat = new ProcessBuilder("sudo", "-n", "cat",
                        boxDir.resolve("compile.err").toString()).start();
                String err = new String(cat.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
                cat.waitFor();
                if (err.isBlank()) {
                    err = "grader 编译失败: status=" + status + " exitcode=" + exitCode;
                }
                return err;
            } catch (Exception e) {
                return "grader 编译失败（无法读取错误信息）: status=" + status;
            }
        } catch (Exception e) {
            return "grader 编译验证异常: " + e.getMessage();
        } finally {
            if (inited) {
                try {
                    new ProcessBuilder("sudo", "-n", "/usr/local/bin/isolate",
                            "--cg", "--cleanup", "-b", String.valueOf(box)).start().waitFor();
                } catch (Exception ignored) {}
            }
            if (metaDir != null) {
                // 清理临时目录
                try {
                    try (var stream = Files.walk(metaDir)) {
                        for (Path p : stream.sorted((a, b) -> -a.compareTo(b)).toList()) {
                            Files.deleteIfExists(p);
                        }
                    }
                } catch (IOException ignored) {}
            }
        }
    }

    private ProblemData loadLatestData(Long problemId) {
        return problemDataMapper.selectOne(new LambdaQueryWrapper<ProblemData>()
                .eq(ProblemData::getProblemId, problemId)
                .orderByDesc(ProblemData::getVersion)
                .last("LIMIT 1"));
    }

    private static boolean shouldIgnoreEntry(String name) {
        if (name == null) return true;
        for (String part : name.split("/")) {
            if ("__MACOSX".equals(part)) return true;
        }
        String basename = name.substring(name.lastIndexOf('/') + 1);
        return basename.startsWith("._")
                || ".DS_Store".equals(basename)
                || "Thumbs.db".equals(basename);
    }

    private static String basenameOf(String path) {
        if (path == null) return "";
        // 路径穿越校验：拒绝含 .. / 绝对路径 / 反斜杠
        if (path.contains("..") || path.startsWith("/") || path.indexOf('\\') >= 0) {
            throw new IllegalArgumentException("非法文件名（含路径穿越）: " + path);
        }
        // 只取最后一段（即使用户把文件放在子目录里，也平铺）
        int slash = path.lastIndexOf('/');
        return slash >= 0 ? path.substring(slash + 1) : path;
    }

    private static String extOf(String filename) {
        if (filename == null) return "";
        int dot = filename.lastIndexOf('.');
        if (dot < 0 || dot == filename.length() - 1) return "";
        return filename.substring(dot + 1);
    }
}
