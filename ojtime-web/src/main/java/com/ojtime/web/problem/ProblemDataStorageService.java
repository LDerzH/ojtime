package com.ojtime.web.problem;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.ojtime.web.common.ResourceNotFoundException;
import com.ojtime.web.config.StorageProperties;
import com.ojtime.web.problem.dto.ProblemDataFileInfo;
import com.ojtime.web.problem.dto.ProblemDataFileVO;
import com.ojtime.web.problem.entity.ProblemData;
import com.ojtime.web.problem.mapper.ProblemDataMapper;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Comparator;
import java.util.List;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import com.ojtime.judge.sandbox.TestCaseFiles;
import com.ojtime.web.problem.entity.Problem;

/**
 * 题目测试数据「存储 / 版本管理」（自 {@link ProblemDataService} 抽出）：
 * 版本化目录布局、当前版本查询、文件读写（原子替换）、目录清点与行数统计。
 *
 * <p>存储布局（版本化目录，判题永远用最新版本）：
 * {@code <storage.root>/problem/<problemId>/v<version>/1.in 1.out ...}。
 * storage_path 记录的是相对 storage root 的路径，判题调度器
 * {@code JudgeDispatcher} 通过 {@code storage.resolve(storage_path)} 定位，
 * 与种子题走同一套可配置路径，无硬编码。</p>
 *
 * <p>本服务只管「落盘 + problem_data 版本行」；zip 解析、校验/配对、checker 判定
 * 由 {@link ProblemDataPackageService} 负责，门面 {@link ProblemDataService} 负责编排。
 * 对外行为与抽出前一致。</p>
 */
@Service
public class ProblemDataStorageService {

    /** 在线预览读取上限：超过则截断（512KB）。 */
    private static final long MAX_PREVIEW_BYTES = 512L * 1024;

    /** 单文件写入上限：5MB。 */
    private static final long MAX_WRITE_BYTES = 5L * 1024 * 1024;

    private final ProblemDataMapper problemDataMapper;
    private final StorageProperties storage;

    public ProblemDataStorageService(ProblemDataMapper problemDataMapper, StorageProperties storage) {
        this.problemDataMapper = problemDataMapper;
        this.storage = storage;
    }

    /** storage 根下的相对路径解析为绝对路径。 */
    public Path resolvePath(String relative) {
        return storage.resolve(relative);
    }

    /** 取某题最新版本的测试数据（按 version 降序取第一条）；不存在返回 null。 */
    public ProblemData loadLatest(Long problemId) {
        return problemDataMapper.selectOne(new LambdaQueryWrapper<ProblemData>()
                .eq(ProblemData::getProblemId, problemId)
                .orderByDesc(ProblemData::getVersion)
                .last("LIMIT 1"));
    }

    /** 取某题当前版本数据记录，缺数据则 404。 */
    public ProblemData requireLatest(Long problemId) {
        ProblemData data = loadLatest(problemId);
        if (data == null) {
            throw new ResourceNotFoundException("题目暂无测试数据: id=" + problemId);
        }
        return data;
    }

    /** 下一个版本号（无数据则从 1 开始）。 */
    public int nextVersion(Long problemId) {
        ProblemData latest = loadLatest(problemId);
        return latest == null ? 1 : latest.getVersion() + 1;
    }

    /** 写入一条 problem_data 版本行并返回实体。 */
    public ProblemData persistVersion(Long problemId, int version, int caseCount,
                                      String checkerType, String spjPath, String storagePath) {
        ProblemData pd = new ProblemData();
        pd.setProblemId(problemId);
        pd.setVersion(version);
        pd.setCaseCount(caseCount);
        pd.setCheckerType(checkerType);
        pd.setSpjPath(spjPath);
        pd.setStoragePath(storagePath);
        problemDataMapper.insert(pd);
        return pd;
    }

    /** 通用更新：按 id 更新 problem_data 行的所有非空字段。 */
    public void update(ProblemData data) {
        if (data == null || data.getId() == null) return;
        problemDataMapper.updateById(data);
    }

    /** 回写某版本的 case_count。 */
    public void updateCaseCount(ProblemData data, int count) {
        data.setCaseCount(count);
        problemDataMapper.updateById(data);
    }

    /**
     * 回写某版本「显式设置的各测试点分数」。
     *
     * @param data    版本行
     * @param json    JSON 整数数组文本（{@code "[33,33,34]"}）；null / 空 = 清空显式设置（回退默认规则）
     */
    public void updateCaseScores(ProblemData data, String json) {
        data.setCaseScores(json == null || json.isBlank() ? null : json);
        problemDataMapper.update(null, new LambdaUpdateWrapper<ProblemData>()
                .eq(ProblemData::getId, data.getId()).set(ProblemData::getCaseScores, data.getCaseScores()));
    }

    /**
     * 回写某版本的「子任务分组配置」（阶段66）。
     *
     * @param data 版本行
     * @param json JSON 数组文本；null / 空 = 清空（回退阶段62 默认规则）
     */
    public void updateSubtaskConfig(ProblemData data, String json) {
        data.setSubtaskConfig(json == null || json.isBlank() ? null : json);
        problemDataMapper.update(null, new LambdaUpdateWrapper<ProblemData>()
                .eq(ProblemData::getId, data.getId()).set(ProblemData::getSubtaskConfig, data.getSubtaskConfig()));
    }

    /** 当前版本数据目录（绝对、规范化、限定在 storage 根内）。 */
    public Path currentDataDir(ProblemData data) {
        Path root = storage.rootPath().toAbsolutePath().normalize();
        Path dir = storage.resolve(data.getStoragePath()).toAbsolutePath().normalize();
        if (!dir.startsWith(root)) {
            throw new IllegalArgumentException("非法数据目录");
        }
        return dir;
    }

    /** 落盘整包测试点（先建目录，再逐个写 in/out）。 */
    public void writePackageDir(Path dir, List<DataPackageParser.TestCase> cases) throws IOException {
        Files.createDirectories(dir);
        for (DataPackageParser.TestCase tc : cases) {
            Files.write(dir.resolve(tc.getIdx() + ".in"), tc.getIn());
            if (tc.getOut() != null) {
                Files.write(dir.resolve(tc.getIdx() + ".out"), tc.getOut());
            }
        }
    }

    /** 读取单个测试点文件内容（在线预览；大文件返回截断内容）。 */
    public ProblemDataFileVO readFileContent(String name, Path target) {
        long size;
        try {
            size = Files.size(target);
        } catch (IOException e) {
            throw new IllegalStateException("读取测试点文件失败: " + e.getMessage(), e);
        }
        boolean truncated = size > MAX_PREVIEW_BYTES;
        byte[] bytes;
        try (InputStream in = Files.newInputStream(target)) {
            bytes = in.readNBytes((int) Math.min(size, MAX_PREVIEW_BYTES));
        } catch (IOException e) {
            throw new IllegalStateException("读取测试点文件失败: " + e.getMessage(), e);
        }
        // new String(bytes, UTF-8) 对非法字节采用替换（U+FFFD），不会抛异常
        String content = new String(bytes, StandardCharsets.UTF_8);
        ProblemDataFileVO vo = new ProblemDataFileVO();
        vo.setName(name);
        vo.setContent(content);
        vo.setSize(size);
        vo.setTruncated(truncated);
        vo.setLines(truncated ? null : countLines(bytes));
        return vo;
    }

    /** 文件元信息列表（文件名 + 大小 + 行数；大文件不算行数）。 */
    public List<ProblemDataFileInfo> listFileInfos(Path dir) {
        if (dir == null || !Files.isDirectory(dir)) {
            return List.of();
        }
        try (var stream = Files.list(dir)) {
            return stream.filter(Files::isRegularFile)
                    .filter(p -> ProblemDataPackageService.isDataFileName(p.getFileName().toString()))
                    .sorted((a, b) -> fileNameComparator()
                            .compare(a.getFileName().toString(), b.getFileName().toString()))
                    .map(p -> {
                        ProblemDataFileInfo info = new ProblemDataFileInfo();
                        info.setName(p.getFileName().toString());
                        try {
                            long size = Files.size(p);
                            info.setSize(size);
                            if (size <= MAX_PREVIEW_BYTES) {
                                info.setLines(countLines(Files.readAllBytes(p)));
                            }
                        } catch (IOException e) {
                            info.setSize(0);
                        }
                        return info;
                    })
                    .toList();
        } catch (Exception e) {
            return List.of();
        }
    }

    /** 重算 case_count：当前版本目录内 .in 文件的数量（交互题同样按 .in 计）。 */
    public int recomputeCaseCount(Path dir) {
        if (dir == null || !Files.isDirectory(dir)) {
            return 0;
        }
        try (var stream = Files.list(dir)) {
            return (int) stream.filter(Files::isRegularFile)
                    .map(p -> p.getFileName().toString())
                    .filter(n -> n.matches("^[0-9]{1,9}\\.in$"))
                    .count();
        } catch (Exception e) {
            return 0;
        }
    }

    /** Passing null is reserved for the explicit full inventory filter in the management screen. */
    public Map<Long, String> textDataIssues(Collection<Long> ids) {
        if (ids != null && ids.isEmpty()) return Map.of();
        Map<Long, String> issues = new LinkedHashMap<>();
        for (ProblemData data : problemDataMapper.textDataInventory(ids)) {
            String issue = textDataIssue(data);
            if (issue != null) issues.put(data.getProblemId(), issue);
        }
        return issues;
    }

    private String textDataIssue(ProblemData data) {
        if (data == null || data.getStoragePath() == null || data.getStoragePath().isBlank()) return "未上传测试数据";
        try {
            return TestCaseFiles.scan(currentDataDir(data)).checkCount(data.getCaseCount());
        } catch (IllegalArgumentException e) {
            return "测试数据路径无效";
        }
    }

    public static boolean usesTextPairs(Problem problem, ProblemData data) {
        return "normal".equalsIgnoreCase(problem.getType()) && (data == null || data.getCheckerType() == null
                || "diff".equalsIgnoreCase(data.getCheckerType()));
    }

    public boolean hasData(Problem problem) {
        ProblemData data = loadLatest(problem.getId());
        return usesTextPairs(problem, data) ? textDataIssue(data) == null : data != null;
    }

    public void requireReady(Problem problem) {
        if (!"normal".equalsIgnoreCase(problem.getType())) return;
        ProblemData data = loadLatest(problem.getId());
        if (usesTextPairs(problem, data)) requireReady(problem.getPid(), textDataIssue(data));
    }

    public void requireReady(Map<Long, String> pids) {
        textDataIssues(pids.keySet()).forEach((id, issue) -> requireReady(pids.get(id), issue));
    }

    private void requireReady(String pid, String issue) {
        if (issue != null) throw new IllegalArgumentException("题目 " + pid + " 测试数据不完整（" + issue + "），请联系出题人");
    }

    public static void checkWriteSize(String content) {
        if (content.getBytes(StandardCharsets.UTF_8).length > MAX_WRITE_BYTES) {
            throw new IllegalArgumentException("单文件内容超过 5MB 上限");
        }
    }

    /** 原子替换写文件（同目录临时文件 + rename）。 */
    public static void atomicWrite(Path target, String content) {
        Path dir = target.getParent();
        Path tmp = null;
        try {
            tmp = Files.createTempFile(dir, ".ojtmp", ".swap");
            Files.writeString(tmp, content, StandardCharsets.UTF_8);
            // 保留原文件权限（createTempFile 默认 600）；原文件不存在时用 644
            try {
                var perms = Files.exists(target)
                        ? Files.getPosixFilePermissions(target)
                        : PosixFilePermissions.fromString("rw-r--r--");
                Files.setPosixFilePermissions(tmp, perms);
            } catch (UnsupportedOperationException | IOException ignored) {
                // 非 POSIX 文件系统：忽略
            }
            try {
                Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
            }
            tmp = null;
        } catch (IOException e) {
            throw new IllegalStateException("写入测试点文件失败: " + e.getMessage(), e);
        } finally {
            if (tmp != null) {
                try {
                    Files.deleteIfExists(tmp);
                } catch (IOException ignored) {
                    // 清理失败不掩盖主错误
                }
            }
        }
    }

    /** 递归删除目录（best-effort，失败静默）。 */
    public static void deleteQuietly(Path dir) {
        if (dir == null || !Files.exists(dir)) {
            return;
        }
        try (var stream = Files.walk(dir)) {
            for (Path p : stream.sorted(Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(p);
            }
        } catch (Exception ignored) {
            // 清理失败不掩盖主错误
        }
    }

    /** 行数统计：'\n' 个数 + 末尾非换行的收尾行（与常见编辑器一致）。 */
    private static int countLines(byte[] bytes) {
        if (bytes.length == 0) {
            return 0;
        }
        int lines = 0;
        for (byte b : bytes) {
            if (b == '\n') {
                lines++;
            }
        }
        if (bytes[bytes.length - 1] != '\n') {
            lines++;
        }
        return lines;
    }

    /** 文件名排序：先按数字序号，再按 in < out < ans。 */
    private static Comparator<String> fileNameComparator() {
        return Comparator.comparingInt(ProblemDataStorageService::indexOfName)
                .thenComparingInt(ProblemDataStorageService::extOrder);
    }

    private static int indexOfName(String name) {
        int dot = name.indexOf('.');
        try {
            return Integer.parseInt(dot > 0 ? name.substring(0, dot) : name);
        } catch (NumberFormatException e) {
            return Integer.MAX_VALUE;
        }
    }

    private static int extOrder(String name) {
        if (name.endsWith(".in")) {
            return 0;
        }
        if (name.endsWith(".out")) {
            return 1;
        }
        return 2;
    }
}
