package com.ojtime.web.problem;

import com.ojtime.web.config.StorageProperties;
import com.ojtime.web.problem.entity.Problem;
import com.ojtime.web.problem.mapper.ProblemMapper;
import org.springframework.stereotype.Service;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Pattern;

/**
 * 题目测试数据「校验 / 解析 / 配对」（自 {@link ProblemDataService} 抽出）：
 * 文件名白名单（防路径穿越闸门）、zip 解析 seam、checker / 交互题判定、in/out 配对。
 *
 * <p>存储与版本管理由 {@link ProblemDataStorageService} 负责，门面
 * {@link ProblemDataService} 负责编排。对外行为与抽出前一致。</p>
 */
@Service
public class ProblemDataPackageService {

    /**
     * 测试数据文件名白名单：仅 {@code 数字.in|out|ans}。
     *
     * <p>这是防路径穿越的第一道闸门：任何含 {@code /}、{@code \}、{@code ..}、空白的名字
     * 都匹配不上，直接 400。</p>
     */
    private static final Pattern DATA_FILE_NAME = Pattern.compile("^[0-9]{1,9}\\.(in|out|ans)$");

    private final ProblemMapper problemMapper;
    private final StorageProperties storage;

    public ProblemDataPackageService(ProblemMapper problemMapper, StorageProperties storage) {
        this.problemMapper = problemMapper;
        this.storage = storage;
    }

    /** zip 解析 seam（供门面调用；异常翻译仍由调用方处理，保持原行为）。 */
    public DataPackageParser.ParsedPackage parse(InputStream in, boolean requireOut) throws java.io.IOException {
        return DataPackageParser.parse(in, requireOut);
    }

    /**
     * 判断某题的数据应使用哪种校验：
     * <ul>
     *   <li>交互题：{@code ["interactive", 交互器相对路径]}（交互器可后续上传）</li>
     *   <li>特判题且已配置 checker → {@code ["spj", 相对路径]}</li>
     *   <li>否则 {@code ["diff", null]}</li>
     * </ul>
     */
    public String[] resolveChecker(Long problemId) {
        Problem p = problemMapper.selectById(problemId);
        if (p != null && "interactive".equalsIgnoreCase(p.getType())) {
            String rel = ProblemInteractorService.interactorRelativePath(problemId);
            boolean configured = Files.isRegularFile(storage.resolve(rel));
            return new String[]{"interactive", configured ? rel : null};
        }
        if (p != null && "grader".equalsIgnoreCase(p.getType())) {
            // 函数式交互题：在 problem/<id>/grader/ 目录下找 grader 源码
            String dirRel = ProblemGraderService.graderRelativeDir(problemId);
            Path dir = storage.resolve(dirRel);
            String graderFile = findGraderFile(dir);
            if (graderFile != null) {
                // 检查是否配置了 scorer：有 scorer 则走 scorer 判分，否则走 diff（grader 自带）
                String scorerRel = ProblemScorerService.scorerRelativePath(problemId);
                boolean hasScorer = Files.isRegularFile(storage.resolve(scorerRel));
                if (hasScorer) {
                    return new String[]{"scorer", dirRel + "/" + graderFile};
                }
                return new String[]{"grader", dirRel + "/" + graderFile};
            }
            return new String[]{"grader", null};
        }
        // 只要 checker 源码存在（含题目类型标为 spj，或数据包内嵌 checker.cpp 后被落盘）即走 spj
        String rel = ProblemCheckerService.checkerRelativePath(problemId);
        boolean configured = Files.isRegularFile(storage.resolve(rel));
        if (configured) {
            return new String[]{"spj", rel};
        }
        return new String[]{"diff", null};
    }

    /** 在目录中找 grader 源码文件（*_grader.cpp / grader.cpp，大小写不敏感）。 */
    private String findGraderFile(Path dir) {
        if (dir == null || !Files.isDirectory(dir)) return null;
        try (var stream = Files.list(dir)) {
            for (Path p : stream.toList()) {
                if (!Files.isRegularFile(p)) continue;
                String name = p.getFileName().toString().toLowerCase();
                if (name.endsWith(".cpp") || name.endsWith(".cc") || name.endsWith(".cxx")) {
                    if (name.contains("grader")) {
                        return p.getFileName().toString();
                    }
                }
            }
        } catch (Exception ignored) {}
        return null;
    }

    /** 题目是否为交互题。 */
    public boolean isInteractive(Long problemId) {
        Problem p = problemMapper.selectById(problemId);
        return p != null && "interactive".equalsIgnoreCase(p.getType());
    }

    /**
     * 文件名白名单校验（防路径穿越第一道闸门）。
     *
     * <p>严格逐字匹配 {@code ^[0-9]{1,9}\.(in|out|ans)$}：不做 trim，含前/后空白、
     * 分隔符、{@code ..} 等一律拒绝。</p>
     */
    public static String normalizeName(String raw) {
        if (raw == null) {
            throw new IllegalArgumentException("缺少文件名参数 name");
        }
        if (!isDataFileName(raw)) {
            throw new IllegalArgumentException("非法测试数据文件名（仅允许 数字.in / 数字.out / 数字.ans）: " + raw);
        }
        return raw;
    }

    /** 是否为合法测试数据文件名。 */
    public static boolean isDataFileName(String name) {
        return name != null && DATA_FILE_NAME.matcher(name).matches();
    }

    /**
     * 在指定目录内解析文件名，校验解析后路径的父目录仍为该目录（防穿越）。
     */
    public static Path resolveInDir(Path dir, String name) {
        Path target = dir.resolve(name).normalize();
        if (!dir.equals(target.getParent()) || !target.startsWith(dir)) {
            throw new IllegalArgumentException("非法文件路径: " + name);
        }
        return target;
    }

    /**
     * 给定成对的测试点文件名，返回其配对文件名；
     * 非 {@code .in} / {@code .out} 返回 {@code null}。
     */
    public static String counterpart(String name) {
        if (name.endsWith(".in")) {
            return name.substring(0, name.length() - 3) + ".out";
        }
        if (name.endsWith(".out")) {
            return name.substring(0, name.length() - 4) + ".in";
        }
        return null;
    }
}
