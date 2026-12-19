package com.ojtime.web.problem;

import com.ojtime.web.sensitive.SensitiveGuard;
import com.ojtime.web.audit.Audit;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ojtime.web.common.ResourceNotFoundException;
import com.ojtime.web.problem.dto.ProblemDataFileInfo;
import com.ojtime.web.problem.dto.ProblemDataFileSaveRequest;
import com.ojtime.web.problem.dto.ProblemDataFileVO;
import com.ojtime.web.problem.dto.ProblemDataVO;
import com.ojtime.web.problem.dto.SubtaskVO;
import com.ojtime.web.problem.entity.ProblemData;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * 题目测试数据服务：zip 上传（解析 + 版本化落盘 + 写 problem_data）、当前版本查询、单文件读写。
 *
 * <p>存储布局（版本化目录，判题永远用最新版本）：
 * {@code <storage.root>/problem/<problemId>/v<version>/1.in 1.out ...}。
 * storage_path 记录的是相对 storage root 的路径，判题调度器
 * {@code JudgeDispatcher} 通过 {@code storage.resolve(storage_path)} 定位，
 * 与种子题走同一套可配置路径，无硬编码。</p>
 *
 * <p><b>门面（facade）</b>：本类保留上传 / 查询 / 单文件 CRUD 的编排；文件落盘、原子写、
 * 版本行读写、目录清点已迁至 {@link ProblemDataStorageService}；文件名白名单、zip 解析 seam、
 * checker / 交互题判定、in/out 配对已迁至 {@link ProblemDataPackageService}。本类公有方法签名
 * 一字不变，供既有调用方（ProblemDataController 等）零改动使用。</p>
 */
@Service
public class ProblemDataService {

    private static final Logger log = LoggerFactory.getLogger(ProblemDataService.class);

    private final ProblemDataStorageService storage;
    private final ProblemDataRevisionService revisions;
    private final ProblemDataPackageService packageService;
    private final ProblemInteractorService interactorService;
    private final ProblemCheckerService problemCheckerService;
    private final ProblemGraderService problemGraderService;
    private final ProblemScorerService problemScorerService;

    public ProblemDataService(ProblemDataStorageService storage,
                              ProblemDataRevisionService revisions,
                              ProblemDataPackageService packageService,
                              ProblemInteractorService interactorService,
                              ProblemCheckerService problemCheckerService,
                              ProblemGraderService problemGraderService,
                              ProblemScorerService problemScorerService) {
        this.storage = storage;
        this.revisions = revisions;
        this.packageService = packageService;
        this.interactorService = interactorService;
        this.problemCheckerService = problemCheckerService;
        this.problemGraderService = problemGraderService;
        this.problemScorerService = problemScorerService;
    }

    /**
     * 上传测试数据 zip：解析 → 写版本化目录 → 写 problem_data（version 递增）。
     *
     * @return 新写入的数据包信息（version/case_count/files）
     */
    @Audit(action = "problem.data.upload", targetType = "problem", idArg = 0)
    @Transactional
    public ProblemDataVO upload(Long problemId, MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("请上传 zip 文件（multipart 字段名 file）");
        }
        String original = file.getOriginalFilename();
        if (original != null && !original.toLowerCase().endsWith(".zip")) {
            throw new IllegalArgumentException("仅支持 .zip 格式的测试数据包");
        }
        if (original != null && !original.isBlank()) {
            com.ojtime.web.auth.CurrentUser cuData = com.ojtime.web.auth.AuthUtils.currentUser();
            SensitiveGuard.check(cuData == null ? null : cuData.id(), "problem-data", original);
        }

        DataPackageParser.ParsedPackage pkg;
        boolean interactive = packageService.isInteractive(problemId);
        try (InputStream in = file.getInputStream()) {
            pkg = packageService.parse(in, !interactive);
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalArgumentException("解析 zip 失败: " + e.getMessage());
        }

        revisions.lock(problemId);
        // 数据包内嵌 interactor.cpp → 自动识别为交互题并保存交互器（「含 interactor 则判为交互题」）
        if (pkg.hasInteractor()) {
            interactorService.saveFromPackage(problemId, pkg.getInteractor());
        }

        // 数据包内嵌 *_grader.cpp + 头文件 → 自动识别为函数式交互题并保存 grader
        if (pkg.hasGrader()) {
            problemGraderService.saveFromPackage(problemId, pkg.getGraderSource(),
                    pkg.getGraderFileName(), pkg.getHeaderFiles());
        }

        // 数据包内嵌 scorer（e_*.cpp / scorer.cpp / *_scorer.cpp）+ 已有 grader → 保存 scorer
        // （scorer 必须和 grader 配合使用，无 grader 时忽略 scorer）
        if (pkg.hasScorer() && pkg.hasGrader()) {
            problemScorerService.saveFromPackage(problemId, pkg.getScorerSource());
        }

        int version = storage.nextVersion(problemId);
        String relative = "problem/" + problemId + "/v" + version;
        Path dir = revisions.reserve(relative);

        try {
            storage.writePackageDir(dir, pkg.getCases());

            // checker 判定（阶段67）：数据包内嵌 checker.cpp 优先——落盘（编译验证）并让本版本走 spj；
            // 否则按题目已有 checker / 类型判定（spj / interactive / diff）
            String[] checker;
            if (pkg.hasChecker()) {
                String rel = problemCheckerService.saveCheckerSource(problemId, pkg.getCheckerSource());
                checker = new String[]{"spj", rel};
            } else {
                checker = packageService.resolveChecker(problemId);
            }
            storage.persistVersion(problemId, version, pkg.caseCount(), checker[0], checker[1], relative);

            // scorer 类型：补充设置 scorer_path
            if ("scorer".equalsIgnoreCase(checker[0])) {
                ProblemData latest = storage.loadLatest(problemId);
                if (latest != null) {
                    latest.setScorerPath(ProblemScorerService.scorerRelativePath(problemId));
                    storage.update(latest);
                }
            }

            log.info("测试数据上传成功 problem={} version=v{} case_count={} checker={} path={}",
                    problemId, version, pkg.caseCount(), checker[0], relative);
        } catch (Exception e) {
            throw new IllegalStateException("保存测试数据失败: " + e.getMessage(), e);
        }
        String[] checker = packageService.resolveChecker(problemId);
        return toVO(problemId, version, pkg.caseCount(), checker[0], checker[1], relative,
                storage.listFileInfos(dir), null, null);
    }

    /**
     * 查询某题当前版本（最新）的测试数据信息，不含文件内容。
     */
    public ProblemDataVO getData(Long problemId) {
        ProblemData data = storage.loadLatest(problemId);
        if (data == null) {
            throw new ResourceNotFoundException("题目暂无测试数据: id=" + problemId);
        }
        Path dir = storage.currentDataDir(data);
        return toVO(problemId, data.getVersion(), data.getCaseCount(),
                data.getCheckerType(), data.getSpjPath(), data.getStoragePath(),
                storage.listFileInfos(dir), data.getCaseScores(), data.getSubtaskConfig());
    }

    /**
     * 设置某题当前版本的「各测试点分数」（显式覆盖，阶段62）。
     *
     * <p>规则：传入的分数个数须等于测试点数（若当前 caseCount 为 0 则不做个数校验），
     * 每个值须为非负整数；传入 {@code null} / 空列表则清空显式设置，
     * 判题回退到「按总分默认规则分配」。</p>
     */
    @Audit(action = "problem.data.case_scores", targetType = "problem", idArg = 0)
    @Transactional
    public ProblemDataVO updateCaseScores(Long problemId, List<Integer> scores) {
        ProblemData data = revisions.beginEdit(problemId);
        if (scores == null || scores.isEmpty()) {
            storage.updateCaseScores(data, null);
            log.info("测试点分数已清空（回退默认规则） problem={}", problemId);
            return getData(problemId);
        }
        int caseCount = data.getCaseCount() == null ? 0 : data.getCaseCount();
        if (caseCount > 0 && scores.size() != caseCount) {
            throw new IllegalArgumentException(
                    "测试点分数个数（" + scores.size() + "）须等于测试点数（" + caseCount + "）");
        }
        for (Integer v : scores) {
            if (v == null || v < 0) {
                throw new IllegalArgumentException("测试点分数必须为非负整数");
            }
        }
        String json;
        try {
            json = OBJECT_MAPPER.writeValueAsString(scores);
        } catch (Exception e) {
            throw new IllegalStateException("序列化测试点分数失败: " + e.getMessage(), e);
        }
        storage.updateCaseScores(data, json);
        log.info("测试点分数已更新 problem={} version=v{} scores={}", problemId, data.getVersion(), json);
        return getData(problemId);
    }

    /**
     * 设置某题当前版本的「子任务分组配置」（阶段66）。
     *
     * <p>保存前做完整校验（id 唯一、score 非负、type 合法、依赖存在不成环、测试点不重复分组等），
     * 非法配置抛 {@link IllegalArgumentException}（HTTP 400）；传入 {@code null} / 空列表则清空，
     * 判题回退到阶段62 的「按测试点给分」默认规则。</p>
     */
    @Audit(action = "problem.data.subtasks", targetType = "problem", idArg = 0)
    @Transactional
    public ProblemDataVO updateSubtasks(Long problemId, List<SubtaskVO> subtasks) {
        ProblemData data = revisions.beginEdit(problemId);
        int caseCount = data.getCaseCount() == null ? 0 : data.getCaseCount();
        List<SubtaskVO> normalized = SubtaskSupport.validate(subtasks, caseCount);
        storage.updateSubtaskConfig(data, SubtaskSupport.toJson(normalized));
        log.info("子任务配置已更新 problem={} version=v{} subtasks={}",
                problemId, data.getVersion(), normalized.size());
        return getData(problemId);
    }

    /**
     * 读取单个测试数据文件内容（在线预览）。
     *
     * <p>安全：文件名白名单 + 仅当前版本目录 + 解析后路径必须落在该目录内（防穿越）。
     * 大文件返回截断内容（{@code truncated=true}）。</p>
     */
    public ProblemDataFileVO readFile(Long problemId, String rawName) {
        String name = ProblemDataPackageService.normalizeName(rawName);
        Path target = resolveCurrentFile(problemId, name);
        if (!Files.isRegularFile(target)) {
            throw new ResourceNotFoundException("测试点文件不存在: " + name);
        }
        return storage.readFileContent(name, target);
    }

    /**
     * 写入单个已存在的测试数据文件（原子替换）。
     *
     * <p>仅允许修改已存在的文件，避免误建孤立文件（新增走 {@link #createFile}）。</p>
     *
     * @return 写入后的文件内容（重读自磁盘，确保与落盘一致）
     */
    @Audit(action = "problem.data.write", targetType = "problem", idArg = 0)
    @Transactional
    public ProblemDataFileVO writeFile(Long problemId, ProblemDataFileSaveRequest req) {
        if (req == null) {
            throw new IllegalArgumentException("请求体不能为空");
        }
        String name = ProblemDataPackageService.normalizeName(req.getName());
        ProblemData data = revisions.beginEdit(problemId);
        Path target = ProblemDataPackageService.resolveInDir(storage.currentDataDir(data), name);
        if (!Files.isRegularFile(target)) {
            throw new IllegalArgumentException("文件不存在，仅允许修改已存在的测试点文件: " + name);
        }
        String content = req.getContent() == null ? "" : req.getContent();
        ProblemDataStorageService.checkWriteSize(content);
        ProblemDataStorageService.atomicWrite(target, content);
        log.info("测试点文件已更新 problem={} file={} bytes={}", problemId, name,
                content.getBytes(StandardCharsets.UTF_8).length);
        return readFile(problemId, name);
    }

    /**
     * 新增测试点文件（保证 in/out 成对）。
     *
     * <p>规则：</p>
     * <ul>
     *   <li>交互题：仅允许新增 {@code N.in}（无 .out）</li>
     *   <li>非交互题：新增 {@code N.in}/{@code N.out} 时，若配对文件已存在则只写本文件；
     *       若配对文件缺失，必须在 {@code counterpartContent} 中一并给出配对内容，二者同时落盘</li>
     * </ul>
     *
     * @return 更新后的测试数据信息（case_count 已重算）
     */
    @Audit(action = "problem.data.create", targetType = "problem", idArg = 0)
    @Transactional
    public ProblemDataVO createFile(Long problemId, ProblemDataFileSaveRequest req) {
        if (req == null) {
            throw new IllegalArgumentException("请求体不能为空");
        }
        String name = ProblemDataPackageService.normalizeName(req.getName());
        ProblemData data = revisions.beginEdit(problemId);
        Path dir = storage.currentDataDir(data);
        Path target = ProblemDataPackageService.resolveInDir(dir, name);
        if (Files.exists(target)) {
            throw new IllegalArgumentException("文件已存在，请直接编辑保存: " + name);
        }
        boolean interactive = packageService.isInteractive(problemId);
        int dot = name.lastIndexOf('.');
        String ext = name.substring(dot + 1);
        String content = req.getContent() == null ? "" : req.getContent();
        ProblemDataStorageService.checkWriteSize(content);

        List<String> toWrite = new ArrayList<>();
        List<String> contents = new ArrayList<>();
        if (interactive) {
            if (!"in".equals(ext)) {
                throw new IllegalArgumentException("交互题仅允许新增 .in 文件: " + name);
            }
            toWrite.add(name);
            contents.add(content);
        } else {
            if (!"in".equals(ext) && !"out".equals(ext)) {
                throw new IllegalArgumentException("非交互题仅允许新增成对的 .in / .out 文件: " + name);
            }
            String counterpart = ProblemDataPackageService.counterpart(name);
            Path counterpartPath = ProblemDataPackageService.resolveInDir(dir, counterpart);
            toWrite.add(name);
            contents.add(content);
            if (!Files.isRegularFile(counterpartPath)) {
                if (req.getCounterpartContent() == null) {
                    throw new IllegalArgumentException(
                            "新增测试点必须保证 in/out 成对：请通过 counterpartContent 一并提供 " + counterpart + " 的内容");
                }
                ProblemDataStorageService.checkWriteSize(req.getCounterpartContent());
                toWrite.add(counterpart);
                contents.add(req.getCounterpartContent());
            }
        }
        for (int i = 0; i < toWrite.size(); i++) {
            ProblemDataStorageService.atomicWrite(dir.resolve(toWrite.get(i)), contents.get(i));
        }
        int count = storage.recomputeCaseCount(dir);
        storage.updateCaseCount(data, count);
        log.info("测试点已新增 problem={} files={} case_count={}", problemId, toWrite, count);
        return getData(problemId);
    }

    /**
     * 下载当前版本全部测试数据为 zip（流式写入，不占内存）。
     *
     * <p>权限：problem.read（教师/管理员）。文件名：{@code <problemId>-data-v<version>.zip}。</p>
     */
    public void downloadZip(Long problemId, HttpServletResponse response) throws IOException {
        ProblemData data = storage.requireLatest(problemId);
        Path dir = storage.currentDataDir(data);

        String filename = problemId + "-data-v" + data.getVersion() + ".zip";
        response.setContentType("application/zip");
        response.setHeader("Content-Disposition",
                "attachment; filename=\"" + URLEncoder.encode(filename, StandardCharsets.UTF_8) + "\"");

        List<Path> files;
        try (var stream = Files.list(dir)) {
            files = stream.filter(Files::isRegularFile)
                    .filter(p -> ProblemDataPackageService.isDataFileName(p.getFileName().toString()))
                    .sorted((a, b) -> a.getFileName().toString().compareTo(b.getFileName().toString()))
                    .toList();
        }

        byte[] buf = new byte[8192];
        try (OutputStream out = response.getOutputStream();
             ZipOutputStream zos = new ZipOutputStream(out)) {
            for (Path f : files) {
                zos.putNextEntry(new ZipEntry(f.getFileName().toString()));
                try (InputStream in = Files.newInputStream(f)) {
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        zos.write(buf, 0, n);
                    }
                }
                zos.closeEntry();
            }
            zos.finish();
        }
    }

    /**
     * 下载单个测试数据文件（完整内容，不截断）。
     *
     * <p>权限：problem.read（教师/管理员）。文件名保持原名。</p>
     */
    public void downloadFile(Long problemId, String rawName, HttpServletResponse response) throws IOException {
        String name = ProblemDataPackageService.normalizeName(rawName);
        Path target = resolveCurrentFile(problemId, name);
        if (!Files.isRegularFile(target)) {
            throw new ResourceNotFoundException("测试点文件不存在: " + name);
        }
        long size = Files.size(target);

        response.setContentType("application/octet-stream");
        response.setHeader("Content-Disposition",
                "attachment; filename=\"" + URLEncoder.encode(name, StandardCharsets.UTF_8) + "\"");
        response.setContentLengthLong(size);

        byte[] buf = new byte[8192];
        try (InputStream in = Files.newInputStream(target);
             OutputStream out = response.getOutputStream()) {
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
        }
    }

    /**
     * 删除测试点文件（成对删除）。
     *
     * <p>删 {@code N.in} 时若 {@code N.out} 存在则一并删除（反之亦然），避免留下孤立文件；
     * 交互题只有 .in，直接删单个。删除后重算 case_count。</p>
     *
     * @return 更新后的测试数据信息（case_count 已重算）
     */
    @Audit(action = "problem.data.delete", targetType = "problem", idArg = 0)
    @Transactional
    public ProblemDataVO deleteFile(Long problemId, String rawName) {
        String name = ProblemDataPackageService.normalizeName(rawName);
        ProblemData data = revisions.beginEdit(problemId);
        Path dir = storage.currentDataDir(data);
        Path target = ProblemDataPackageService.resolveInDir(dir, name);
        if (!Files.isRegularFile(target)) {
            throw new ResourceNotFoundException("测试点文件不存在: " + name);
        }
        boolean interactive = packageService.isInteractive(problemId);
        int dot = name.lastIndexOf('.');
        String ext = name.substring(dot + 1);
        List<String> removed = new ArrayList<>();
        try {
            Files.delete(target);
            removed.add(name);
            if (!interactive && ("in".equals(ext) || "out".equals(ext))) {
                String counterpart = ProblemDataPackageService.counterpart(name);
                Path counterpartPath = dir.resolve(counterpart).normalize();
                if (counterpartPath.getParent().equals(dir) && Files.isRegularFile(counterpartPath)) {
                    Files.delete(counterpartPath);
                    removed.add(counterpart);
                }
            }
        } catch (IOException e) {
            throw new IllegalStateException("删除测试点文件失败: " + e.getMessage(), e);
        }
        int count = storage.recomputeCaseCount(dir);
        storage.updateCaseCount(data, count);
        log.info("测试点已删除 problem={} files={} case_count={}", problemId, removed, count);
        return getData(problemId);
    }

    // ------------------------------------------------------------------
    // 内部
    // ------------------------------------------------------------------

    /** 定位某题当前版本目录下的文件路径（白名单 + 双重防穿越）。 */
    private Path resolveCurrentFile(Long problemId, String name) {
        ProblemData data = storage.requireLatest(problemId);
        return ProblemDataPackageService.resolveInDir(storage.currentDataDir(data), name);
    }

    private ProblemDataVO toVO(Long problemId, Integer version, Integer caseCount,
                               String checkerType, String spjPath,
                               String storagePath, List<ProblemDataFileInfo> fileInfos,
                               String caseScoresJson, String subtaskConfigJson) {
        ProblemDataVO vo = new ProblemDataVO();
        vo.setProblemId(problemId);
        vo.setVersion(version);
        vo.setCaseCount(caseCount);
        vo.setCheckerType(checkerType == null ? "diff" : checkerType);
        vo.setSpjPath(spjPath);
        vo.setStoragePath(storagePath);
        vo.setFileInfos(fileInfos);
        vo.setFiles(fileInfos.stream().map(ProblemDataFileInfo::getName).toList());
        vo.setCaseScores(parseCaseScores(caseScoresJson));
        vo.setSubtasks(SubtaskSupport.parseVos(subtaskConfigJson));
        return vo;
    }

    /** 解析存储的 case_scores JSON（整数数组）；null / 非法 / 空 → 空列表（表示未显式设置）。 */
    private static List<Integer> parseCaseScores(String json) {
        if (json == null || json.isBlank()) {
            return new ArrayList<>();
        }
        try {
            List<Integer> parsed = OBJECT_MAPPER.readValue(json, new TypeReference<List<Integer>>() {
            });
            return parsed == null ? new ArrayList<>() : parsed;
        } catch (Exception e) {
            log.warn("case_scores 解析失败，按未设置处理: {}", json);
            return new ArrayList<>();
        }
    }

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();
}
