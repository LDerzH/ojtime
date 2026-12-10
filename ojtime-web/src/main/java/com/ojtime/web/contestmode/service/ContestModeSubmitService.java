package com.ojtime.web.contestmode.service;

import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.common.ResourceNotFoundException;
import com.ojtime.web.problem.entity.Problem;
import com.ojtime.web.problem.mapper.ProblemMapper;
import com.ojtime.web.record.entity.User;
import com.ojtime.web.record.mapper.UserMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * 比赛模式提交校验服务。
 *
 * <p>负责：</p>
 * <ul>
 *   <li>解压 zip 并读取目录结构</li>
 *   <li>校验目录层级：{@code <备赛编号>/<题目编号>/<题目编号>.cpp}（备赛编号格式 YHXXXX）</li>
 *   <li>校验代码含 freopen 且文件名正确</li>
 *   <li>提取代码内容，交给正常提交流程</li>
 * </ul>
 */
@Service
public class ContestModeSubmitService {

    private static final Logger log = LoggerFactory.getLogger(ContestModeSubmitService.class);

    /** freopen 检测正则：容忍空格，精确匹配文件名 */
    private static final Pattern FREOPEN_PATTERN = Pattern.compile(
            "freopen\\s*\\(\\s*[\"']([^\"']+)[\"']\\s*,\\s*[\"']([rw])[\"']\\s*,\\s*(stdin|stdout)\\s*\\)");

    private final UserMapper userMapper;
    private final ProblemMapper problemMapper;

    public ContestModeSubmitService(UserMapper userMapper, ProblemMapper problemMapper) {
        this.userMapper = userMapper;
        this.problemMapper = problemMapper;
    }

    /**
     * 生成备赛编号：YH + 用户 id（不足 4 位左补零，超过 4 位原样）。
     * 例：id=2 → YH0002，id=123 → YH0123，id=12345 → YH12345。
     */
    public static String contestNo(Long userId) {
        String s = userId == null ? "0" : String.valueOf(userId);
        while (s.length() < 4) {
            s = "0" + s;
        }
        return "YH" + s;
    }

    /**
     * 校验比赛模式提交并提取代码。
     *
     * @param zipBytes  zip 文件字节
     * @param problemId 题目 id
     * @return 校验结果：成功时含提取出的代码；失败时含失败原因
     */
    public ValidationResult validateAndExtract(byte[] zipBytes, Long problemId) {
        CurrentUser cu = AuthUtils.requireUser();
        User user = userMapper.selectById(cu.id());
        if (user == null) {
            throw new ResourceNotFoundException("用户不存在");
        }
        if (!Boolean.TRUE.equals(user.getContestMode())) {
            return ValidationResult.fail("当前账号未处于备赛状态，不能使用比赛模式提交");
        }

        Problem problem = problemMapper.selectById(problemId);
        if (problem == null || Boolean.TRUE.equals(problem.getDeleted())) {
            throw new ResourceNotFoundException("题目不存在: id=" + problemId);
        }

        String contestNo = contestNo(user.getId());
        String pid = problem.getPid();
        String expectedCppPath = contestNo + "/" + pid + "/" + pid + ".cpp";

        // 1. 解压 zip，收集所有文件路径 + 内容
        Map<String, byte[]> files;
        try {
            files = unzipToMap(zipBytes);
        } catch (IOException e) {
            return ValidationResult.fail("zip 文件解压失败: " + e.getMessage());
        }

        if (files.isEmpty()) {
            return ValidationResult.fail("压缩包为空");
        }

        // 2. 校验目录结构：必须存在 <username>/<pid>/<pid>.cpp
        //    先规范化路径（去掉前导斜杠和 ./ 前缀）
        Map<String, byte[]> normalized = new HashMap<>();
        for (Map.Entry<String, byte[]> e : files.entrySet()) {
            String p = normalizePath(e.getKey());
            if (p != null && !p.isBlank() && !p.endsWith("/")) {
                normalized.put(p, e.getValue());
            }
        }

        // 找 <pid>.cpp 文件
        String targetCpp = null;
        byte[] targetCppBytes = null;
        List<String> cppFiles = new ArrayList<>();
        for (Map.Entry<String, byte[]> e : normalized.entrySet()) {
            String path = e.getKey();
            if (path.endsWith(".cpp")) {
                cppFiles.add(path);
            }
            if (path.equals(expectedCppPath) || path.endsWith("/" + expectedCppPath)) {
                targetCpp = path;
                targetCppBytes = e.getValue();
            }
        }

        if (targetCppBytes == null) {
            // 没找到精确匹配，给出友好错误
            if (cppFiles.isEmpty()) {
                return ValidationResult.fail(
                        "未找到代码文件。要求目录结构为 " + expectedCppPath + "（备赛编号/题目编号/题目编号.cpp）");
            }
            // 列出找到的 cpp 文件辅助调试
            String found = String.join("、", cppFiles.subList(0, Math.min(5, cppFiles.size())));
            if (cppFiles.size() > 5) found += " 等";
            return ValidationResult.fail(
                    "目录结构不正确。要求路径为 " + expectedCppPath
                            + "，找到的 cpp 文件：" + found);
        }

        // 3. 读取代码并校验 freopen
        String code;
        try {
            code = new String(targetCppBytes, StandardCharsets.UTF_8);
        } catch (Exception e) {
            return ValidationResult.fail("代码文件读取失败: " + e.getMessage());
        }

        FreopenCheckResult freopenResult = checkFreopen(code, pid);
        if (!freopenResult.ok) {
            return ValidationResult.fail(freopenResult.message);
        }

        log.info("比赛模式提交校验通过 user={} contestNo={} problem={} path={}", user.getId(), contestNo, pid, targetCpp);
        return ValidationResult.success(code, expectedCppPath);
    }

    /**
     * 校验代码中的 freopen 是否符合要求。
     *
     * <p>必须同时满足：</p>
     * <ul>
     *   <li>存在 {@code freopen("<pid>.in", "r", stdin)}</li>
     *   <li>存在 {@code freopen("<pid>.out", "w", stdout)}</li>
     * </ul>
     */
    private static FreopenCheckResult checkFreopen(String code, String pid) {
        // 先把注释剥掉再匹配：防止学生把 freopen 注释掉后仍被判定为「已包含」
        // （正则本身不识别注释，注释掉的 freopen 文本仍会被匹配到）。
        String stripped = stripComments(code);
        Matcher m = FREOPEN_PATTERN.matcher(stripped);

        boolean hasIn = false;
        boolean hasOut = false;
        String inFile = null;
        String outFile = null;
        List<String> found = new ArrayList<>();

        while (m.find()) {
            String filename = m.group(1);
            String mode = m.group(2);
            String stream = m.group(3);
            found.add(filename + " (" + mode + "/" + stream + ")");
            if ("r".equals(mode) && "stdin".equals(stream)) {
                hasIn = true;
                inFile = filename;
            }
            if ("w".equals(mode) && "stdout".equals(stream)) {
                hasOut = true;
                outFile = filename;
            }
        }

        String expectedIn = pid + ".in";
        String expectedOut = pid + ".out";

        if (!hasIn && !hasOut) {
            return FreopenCheckResult.fail("代码中未找到 freopen 语句。");
        }

        if (!hasIn) {
            return FreopenCheckResult.fail("代码中缺少 freopen 输入文件。");
        }
        if (!hasOut) {
            return FreopenCheckResult.fail("代码中缺少 freopen 输出文件。");
        }

        // 校验文件名精确匹配
        if (!expectedIn.equals(inFile)) {
            return FreopenCheckResult.fail("freopen 输入文件名不正确。");
        }
        if (!expectedOut.equals(outFile)) {
            return FreopenCheckResult.fail("freopen 输出文件名不正确。");
        }

        return FreopenCheckResult.ok();
    }

    /**
     * 剥除 C/C++ 源码中的注释（双斜杠行注释与斜杠星块注释），
     * 便于后续正则只匹配「真实生效」的代码。
     *
     * <p>保守实现：简单状态机，逐字符扫描；字符串/字符字面量内的注释符号
     * 不当作注释起始（避免误剥字符串）。替换注释内容为等长空白/换行，保持行号不变。</p>
     */
    static String stripComments(String src) {
        if (src == null || src.isEmpty()) {
            return src == null ? "" : src;
        }
        StringBuilder out = new StringBuilder(src.length());
        int n = src.length();
        boolean inLine = false;   // 行注释 //
        boolean inBlock = false;  // 块注释 /* */
        boolean inStr = false;    // 字符串 "..."
        boolean inChar = false;   // 字符 '...'
        for (int i = 0; i < n; i++) {
            char c = src.charAt(i);
            char next = (i + 1 < n) ? src.charAt(i + 1) : '\0';
            if (inLine) {
                if (c == '\n') {
                    inLine = false;
                    out.append(c);
                } else {
                    out.append(' ');
                }
                continue;
            }
            if (inBlock) {
                if (c == '*' && next == '/') {
                    inBlock = false;
                    out.append(' ').append(' ');
                    i++;
                } else if (c == '\n') {
                    out.append(c);
                } else {
                    out.append(' ');
                }
                continue;
            }
            if (inStr) {
                out.append(c);
                if (c == '\\' && i + 1 < n) {
                    out.append(next);
                    i++;
                } else if (c == '"') {
                    inStr = false;
                }
                continue;
            }
            if (inChar) {
                out.append(c);
                if (c == '\\' && i + 1 < n) {
                    out.append(next);
                    i++;
                } else if (c == '\'') {
                    inChar = false;
                }
                continue;
            }
            // 正常代码区
            if (c == '/' && next == '/') {
                inLine = true;
                out.append(' ').append(' ');
                i++;
            } else if (c == '/' && next == '*') {
                inBlock = true;
                out.append(' ').append(' ');
                i++;
            } else if (c == '"') {
                inStr = true;
                out.append(c);
            } else if (c == '\'') {
                inChar = true;
                out.append(c);
            } else {
                out.append(c);
            }
        }
        return out.toString();
    }

    /**
     * 解压 zip 到 Map（路径 → 字节）。
     */
    private Map<String, byte[]> unzipToMap(byte[] zipBytes) throws IOException {
        Map<String, byte[]> result = new HashMap<>();
        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(zipBytes))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                if (entry.isDirectory()) continue;
                String name = entry.getName();
                byte[] content = zis.readAllBytes();
                result.put(name, content);
            }
        }
        return result;
    }

    /** 规范化路径：去掉前导 ./ 和 /，统一用 / 分隔。 */
    private static String normalizePath(String path) {
        if (path == null) return null;
        String p = path.replace('\\', '/');
        while (p.startsWith("./")) p = p.substring(2);
        while (p.startsWith("/")) p = p.substring(1);
        return p;
    }

    // ===== 内部结果类 =====

    /** 校验结果 */
    public static class ValidationResult {
        public final boolean success;
        public final String code;
        public final String message;
        public final String submittedPath;

        private ValidationResult(boolean success, String code, String message, String submittedPath) {
            this.success = success;
            this.code = code;
            this.message = message;
            this.submittedPath = submittedPath;
        }

        static ValidationResult success(String code, String submittedPath) {
            return new ValidationResult(true, code, null, submittedPath);
        }

        static ValidationResult fail(String message) {
            return new ValidationResult(false, null, message, null);
        }
    }

    /** freopen 检测结果 */
    public static class FreopenCheckResult {
        final boolean ok;
        final String message;

        private FreopenCheckResult(boolean ok, String message) {
            this.ok = ok;
            this.message = message;
        }

        static FreopenCheckResult ok() {
            return new FreopenCheckResult(true, null);
        }

        static FreopenCheckResult fail(String message) {
            return new FreopenCheckResult(false, message);
        }

        public boolean isOk() {
            return ok;
        }

        public String getMessage() {
            return message;
        }
    }

    /**
     * 公开的 freopen 校验入口（供判题机在「比赛模式提交重测」时复用）。
     *
     * <p>语义与提交时的校验一致：先剥注释再匹配，必须同时包含
     * {@code freopen("<pid>.in", "r", stdin)} 与 {@code freopen("<pid>.out", "w", stdout)}，
     * 且文件名精确匹配。</p>
     */
    public static FreopenCheckResult validateFreopen(String code, String pid) {
        return checkFreopen(code, pid);
    }
}
