package com.ojtime.web.problem;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 测试数据 zip 包解析器（纯 JDK java.util.zip，不引第三方 zip 库）。
 *
 * <p>解析规则（严格照阶段4 需求）：</p>
 * <ul>
 *   <li>文件名只允许 {@code 数字.in / 数字.out / 数字.ans}，如 1.in/1.out、01.in/01.out、1.in/1.ans；
 *       序号相同的 in/out 配对，.ans 视作输出（存储时统一规范为 .out）。</li>
 *   <li>文件可在 zip 根目录或一层子目录内（{@code file.in} 或 {@code dir/file.in}），更深层级拒绝。</li>
 *   <li>按序号数值升序排序；每个 in 必须有对应 out，否则抛出 400 并指明哪个序号缺配对；
 *       配对数量必须 &gt;= 1。</li>
 *   <li>单个解压文件上限 20MB，超出拒绝。</li>
 * </ul>
 *
 * <p><b>安全（必须）</b>：防 zip-slip 路径穿越 —— 拒绝绝对路径、反斜杠分隔符、
 * 任何 {@code ..} 段；测试点只接受 .in/.out/.ans，另允许固定的 {@code interactor.cpp}（交互题）
 * 与 {@code checker.cpp}（SPJ/testlib）两个特例名；本解析器<b>只产出规范化的
 * 数字文件名</b>（{@code idx.in}/{@code idx.out}），调用方写盘时绝不使用 zip 原始路径，
 * 因此恶意 entry 名不可能落到目标目录之外。</p>
 *
 * <p><b>特例源码（阶段67）</b>：包内含 {@code interactor.cpp/.cc/.cxx} → 自动识别为交互题；
 * 包内含 {@code checker.cpp/.cc/.cxx} → 自动启用 SPJ（详见 {@code ParsedPackage#hasChecker}）。
 * 二者均取固定文件名（大小写不敏感，允许一层子目录），不参与测试点配对。</p>
 *
 * <p>macOS/Windows 打包残留（{@code __MACOSX/}、{@code ._*}、{@code .DS_Store}、
 * {@code Thumbs.db}）与目录项静默忽略，避免误伤正常教学 zip。</p>
 */
public final class DataPackageParser {

    private DataPackageParser() {
    }

    /** 单个解压文件大小上限：20MB */
    public static final long MAX_FILE_BYTES = 20L * 1024 * 1024;

    /** 所有解压文件合计大小上限（zip 炸弹兜底） */
    public static final long MAX_TOTAL_BYTES = 200L * 1024 * 1024;

    /** 合法文件名：数字.in / 数字.out / 数字.ans */
    private static final Pattern FILE_PATTERN = Pattern.compile("^(\\d+)\\.(in|out|ans)$");

    /** 交互题交互器源码文件名（大小写不敏感，支持 .cpp/.cc/.cxx），可在根目录或一层子目录内 */
    private static final Pattern INTERACTOR_PATTERN =
            Pattern.compile("^interactor\\.(cpp|cc|cxx)$", Pattern.CASE_INSENSITIVE);

    /**
     * 数据包内 checker 源码文件名（大小写不敏感，支持 .cpp/.cc/.cxx），可在根目录或一层子目录内。
     * 检测到即启用 SPJ（阶段67）：源码落到 stable 目录 {@code problem/<id>/checker/checker.cpp}，
     * 该数据版本 checker_type=spj（见 {@code ProblemDataService#upload}）。
     */
    private static final Pattern CHECKER_PATTERN =
            Pattern.compile("^checker\\.(cpp|cc|cxx)$", Pattern.CASE_INSENSITIVE);

    /**
     * 数据包内 grader（函数式交互题）源码文件名（大小写不敏感，*_grader.cpp / grader.cpp），
     * 可在根目录或一层子目录内。检测到即启用 grader 类型：源码与头文件一起落到
     * {@code problem/<id>/grader/} 目录，该数据版本 checker_type=grader。
     */
    private static final Pattern GRADER_PATTERN =
            Pattern.compile("^.*_grader\\.(cpp|cc|cxx)$|^grader\\.(cpp|cc|cxx)$", Pattern.CASE_INSENSITIVE);

    /**
     * 数据包内 scorer（外部评分器）源码文件名（大小写不敏感）：
     * scorer.cpp / *_scorer.cpp / e_*.cpp（APIO/NOI 风格 e_ 前缀 evaluator），
     * 可在根目录或一层子目录内。检测到且同时有 grader 时启用 scorer 判分：
     * 源码落到 {@code problem/<id>/scorer/scorer.cpp}，该数据版本 checker_type=scorer。
     */
    private static final Pattern SCORER_PATTERN =
            Pattern.compile("^.*_scorer\\.(cpp|cc|cxx)$|^scorer\\.(cpp|cc|cxx)$|^e_.*\\.(cpp|cc|cxx)$",
                    Pattern.CASE_INSENSITIVE);

    /** checker 源码在 zip 中的大小上限（与 SPJ 上传接口一致，1MB）。 */
    public static final long MAX_CHECKER_BYTES = 1024L * 1024;

    /** grader 源码在 zip 中的大小上限（1MB）。 */
    public static final long MAX_GRADER_BYTES = 1024L * 1024;

    /** scorer 源码在 zip 中的大小上限（1MB）。 */
    public static final long MAX_SCORER_BYTES = 1024L * 1024;

    /** 单个头文件大小上限（1MB）。 */
    public static final long MAX_HEADER_BYTES = 1024L * 1024;

    private static final String EXT_IN = "in";

    /**
     * 解析结果：一组已按序号升序排序、in/out 已配对的测试点，
     * 以及（交互题）可选的<b>内嵌交互器源码</b>、可选的<b>内嵌 checker 源码（testlib/SPJ）</b>。
     */
    public static final class ParsedPackage {
        private final List<TestCase> cases;
        private final byte[] interactor;
        private final byte[] checkerSource;
        private final byte[] graderSource;
        private final String graderFileName;
        private final byte[] scorerSource;
        private final List<HeaderFile> headerFiles;

        ParsedPackage(List<TestCase> cases, byte[] interactor, byte[] checkerSource,
                      byte[] graderSource, String graderFileName, byte[] scorerSource,
                      List<HeaderFile> headerFiles) {
            this.cases = cases;
            this.interactor = interactor;
            this.checkerSource = checkerSource;
            this.graderSource = graderSource;
            this.graderFileName = graderFileName;
            this.scorerSource = scorerSource;
            this.headerFiles = headerFiles;
        }

        public List<TestCase> getCases() {
            return cases;
        }

        public int caseCount() {
            return cases.size();
        }

        /** 数据包内嵌的交互器源码（{@code interactor.cpp}）字节；无则为 null。 */
        public byte[] getInteractor() {
            return interactor;
        }

        /** 数据包是否内嵌了交互器源码（即「含 interactor 则判为交互题」的判定依据）。 */
        public boolean hasInteractor() {
            return interactor != null && interactor.length > 0;
        }

        /** 数据包内嵌的 checker 源码（{@code checker.cpp}）字节；无则为 null。 */
        public byte[] getCheckerSource() {
            return checkerSource;
        }

        /** 数据包是否内嵌了 checker 源码（即「含 checker.cpp 则启用 SPJ」的判定依据）。 */
        public boolean hasChecker() {
            return checkerSource != null && checkerSource.length > 0;
        }

        /** 数据包内嵌的 grader 源码（{@code *_grader.cpp}）字节；无则为 null。 */
        public byte[] getGraderSource() {
            return graderSource;
        }

        /** grader 源文件名（含扩展名）；无则为 null。 */
        public String getGraderFileName() {
            return graderFileName;
        }

        /** 数据包是否内嵌了 grader 源码（即「含 *_grader.cpp 则为函数式交互题」的判定依据）。 */
        public boolean hasGrader() {
            return graderSource != null && graderSource.length > 0;
        }

        /** 数据包内嵌的 scorer（外部评分器）源码字节；无则为 null。 */
        public byte[] getScorerSource() {
            return scorerSource;
        }

        /** 数据包是否内嵌了 scorer 源码（含 scorer.cpp / *_scorer.cpp / e_*.cpp）。 */
        public boolean hasScorer() {
            return scorerSource != null && scorerSource.length > 0;
        }

        /** 数据包内嵌的头文件列表（{@code *.h / *.hpp / *.hxx}）；无则为空列表。 */
        public List<HeaderFile> getHeaderFiles() {
            return headerFiles == null ? List.of() : headerFiles;
        }
    }

    /** 头文件数据（文件名 + 内容字节）。 */
    public record HeaderFile(String name, byte[] content) {}

    /**
     * 单个测试点（已配对）。
     */
    public static final class TestCase {
        private final int idx;
        private final byte[] in;
        private final byte[] out;

        TestCase(int idx, byte[] in, byte[] out) {
            this.idx = idx;
            this.in = in;
            this.out = out;
        }

        public int getIdx() {
            return idx;
        }

        public byte[] getIn() {
            return in;
        }

        public byte[] getOut() {
            return out;
        }

        /** 供程序化构造（如缺题雷达入库时由 生成器+标程 产出测试点）。 */
        public static TestCase of(int idx, byte[] in, byte[] out) {
            return new TestCase(idx, in, out);
        }
    }

    private static final class EntryInfo {
        final int idx;
        final boolean isIn;

        EntryInfo(int idx, boolean isIn) {
            this.idx = idx;
            this.isIn = isIn;
        }
    }

    /**
     * 解析 zip 流（要求 in/out 成对，用于普通/SPJ/提交答案题）。
     *
     * @param in zip 输入流（调用方负责关闭）
     * @return 解析结果
     * @throws IllegalArgumentException 包内容非法（映射 400）
     * @throws IOException              读取失败
     */
    public static ParsedPackage parse(InputStream in) throws IOException {
        return parse(in, true);
    }

    /**
     * 解析 zip 流。
     *
     * @param in            zip 输入流（调用方负责关闭）
     * @param requireOutput 是否要求每个测试点都有配套输出（N.out）；交互题只需 N.in，传 false
     * @return 解析结果
     * @throws IllegalArgumentException 包内容非法（映射 400）
     * @throws IOException              读取失败
     */
    public static ParsedPackage parse(InputStream in, boolean requireOutput) throws IOException {
        Map<Integer, byte[]> ins = new HashMap<>();
        Map<Integer, byte[]> outs = new HashMap<>();
        byte[] interactorBytes = null;
        byte[] checkerBytes = null;
        byte[] graderBytes = null;
        String graderFileName = null;
        byte[] scorerBytes = null;
        List<HeaderFile> headerFiles = new ArrayList<>();
        long totalBytes = 0;

        // 阶段58：先把流缓冲到临时文件，再用 ZipFile（基于「中央目录」）读取。
        // 原因：JDK ZipInputStream / commons-compress ZipArchiveInputStream 对某些打包工具
        // 产生的「data descriptor」条目会拒绝（报 only DEFLATED entries can have EXT descriptor
        // 或 Unsupported feature data descriptor used in entry）。ZipFile 读中央目录，
        // 能正确处理 STORED/DEFLATED 带或不带 data descriptor 的所有合法 zip。
        java.nio.file.Path tmp = java.nio.file.Files.createTempFile("ojdata-", ".zip");
        try {
            try (java.io.OutputStream os = java.nio.file.Files.newOutputStream(tmp)) {
                in.transferTo(os);
            }
            try (java.util.zip.ZipFile zf = new java.util.zip.ZipFile(tmp.toFile())) {
                java.util.Enumeration<? extends java.util.zip.ZipEntry> en = zf.entries();
                while (en.hasMoreElements()) {
                    java.util.zip.ZipEntry entry = en.nextElement();
                    if (entry.isDirectory()) {
                        continue;
                    }
                    String name = entry.getName();
                    if (shouldIgnore(name)) {
                        continue;
                    }
                    // 交互器源码：识别并接管（不参与测试点配对）；同一包内重复则拒绝
                    if (isInteractorEntry(name)) {
                        byte[] data = readEntryFromZipFile(zf, entry);
                        totalBytes += data.length;
                        if (totalBytes > MAX_TOTAL_BYTES) {
                            throw new IllegalArgumentException("解压后总大小超过上限");
                        }
                        if (interactorBytes != null) {
                            throw new IllegalArgumentException("zip 中存在多个交互器源文件（interactor.cpp/.cc/.cxx）");
                        }
                        interactorBytes = data;
                        continue;
                    }
                    // checker 源码（testlib 风格 / SPJ）：识别并接管（不参与测试点配对）；同一包内重复则拒绝
                    if (isCheckerEntry(name)) {
                        byte[] data = readEntryFromZipFile(zf, entry);
                        if (data.length > MAX_CHECKER_BYTES) {
                            throw new IllegalArgumentException("checker 源码超过 1MB 上限: " + name);
                        }
                        totalBytes += data.length;
                        if (totalBytes > MAX_TOTAL_BYTES) {
                            throw new IllegalArgumentException("解压后总大小超过上限");
                        }
                        if (checkerBytes != null) {
                            throw new IllegalArgumentException("zip 中存在多个 checker 源文件（checker.cpp/.cc/.cxx）");
                        }
                        checkerBytes = data;
                        continue;
                    }
                    // grader 源码（函数式交互题）：识别并接管（不参与测试点配对）；同一包内重复则拒绝
                    if (isGraderEntry(name)) {
                        byte[] data = readEntryFromZipFile(zf, entry);
                        if (data.length > MAX_GRADER_BYTES) {
                            throw new IllegalArgumentException("grader 源码超过 1MB 上限: " + name);
                        }
                        totalBytes += data.length;
                        if (totalBytes > MAX_TOTAL_BYTES) {
                            throw new IllegalArgumentException("解压后总大小超过上限");
                        }
                        if (graderBytes != null) {
                            throw new IllegalArgumentException("zip 中存在多个 grader 源文件（*_grader.cpp/.cc/.cxx），请只保留一个");
                        }
                        graderBytes = data;
                        graderFileName = name.substring(name.lastIndexOf('/') + 1);
                        continue;
                    }
                    // scorer（外部评分器）：识别并接管（不参与测试点配对）；同一包内重复则拒绝
                    if (isScorerEntry(name)) {
                        byte[] data = readEntryFromZipFile(zf, entry);
                        if (data.length > MAX_SCORER_BYTES) {
                            throw new IllegalArgumentException("scorer 源码超过 1MB 上限: " + name);
                        }
                        totalBytes += data.length;
                        if (totalBytes > MAX_TOTAL_BYTES) {
                            throw new IllegalArgumentException("解压后总大小超过上限");
                        }
                        if (scorerBytes != null) {
                            throw new IllegalArgumentException("zip 中存在多个 scorer 源文件（scorer.cpp / *_scorer.cpp / e_*.cpp），请只保留一个");
                        }
                        scorerBytes = data;
                        continue;
                    }
                    // 头文件（grader 配套）：识别并接管
                    if (isHeaderEntry(name)) {
                        byte[] data = readEntryFromZipFile(zf, entry);
                        if (data.length > MAX_HEADER_BYTES) {
                            throw new IllegalArgumentException("头文件超过 1MB 上限: " + name);
                        }
                        totalBytes += data.length;
                        if (totalBytes > MAX_TOTAL_BYTES) {
                            throw new IllegalArgumentException("解压后总大小超过上限");
                        }
                        String hName = name.substring(name.lastIndexOf('/') + 1);
                        headerFiles.add(new HeaderFile(hName, data));
                        continue;
                    }
                    EntryInfo info = classify(name);
                    byte[] data = readEntryFromZipFile(zf, entry);
                    totalBytes += data.length;
                    if (totalBytes > MAX_TOTAL_BYTES) {
                        throw new IllegalArgumentException("解压后总大小超过上限");
                    }
                    if (info.isIn) {
                        if (ins.put(info.idx, data) != null) {
                            throw new IllegalArgumentException("测试点序号重复: " + info.idx + ".in");
                        }
                    } else {
                        if (outs.put(info.idx, data) != null) {
                            throw new IllegalArgumentException("测试点序号重复: " + info.idx + " 的输出文件");
                        }
                    }
                }
            }
        } finally {
            try {
                java.nio.file.Files.deleteIfExists(tmp);
            } catch (IOException ignore) {
                // 临时文件清理失败不影响主流程
            }
        }

        TreeSet<Integer> idxs = new TreeSet<>();
        idxs.addAll(ins.keySet());
        idxs.addAll(outs.keySet());
        if (idxs.isEmpty()) {
            throw new IllegalArgumentException("zip 中没有找到任何测试点（需 "
                    + (requireOutput ? "数字.in 与数字.out 配对" : "数字.in") + "）");
        }

        // 数据包内嵌交互器 → 自动按交互题处理（只需 N.in，不要求 N.out）
        boolean needOutput = requireOutput && interactorBytes == null;

        List<TestCase> cases = new ArrayList<>(idxs.size());
        for (int idx : idxs) {
            byte[] inBytes = ins.get(idx);
            byte[] outBytes = outs.get(idx);
            if (inBytes == null) {
                throw new IllegalArgumentException("测试点 " + idx + " 缺少输入文件: " + idx + ".in");
            }
            if (outBytes == null && needOutput) {
                throw new IllegalArgumentException("测试点 " + idx + " 缺少输出文件: " + idx + ".out 或 " + idx
                        + ".ans（若为交互题，请在数据包内提供 interactor.cpp，或先上传交互器）");
            }
            cases.add(new TestCase(idx, inBytes, outBytes));
        }
        return new ParsedPackage(cases, interactorBytes, checkerBytes,
                graderBytes, graderFileName, scorerBytes, headerFiles);
    }

    // ------------------------------------------------------------------
    // 内部
    // ------------------------------------------------------------------

    /** 目录项 / 打包残留静默忽略。 */
    private static boolean shouldIgnore(String name) {
        if (name == null) {
            return true;
        }
        for (String part : name.split("/")) {
            if ("__MACOSX".equals(part)) {
                return true;
            }
        }
        String basename = name.substring(name.lastIndexOf('/') + 1);
        return basename.startsWith("._")
                || ".DS_Store".equals(basename)
                || "Thumbs.db".equals(basename);
    }

    /** 校验 entry 名并提取序号 + 类型；非法则抛 IllegalArgumentException（映射 400）。 */
    private static EntryInfo classify(String name) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("zip 中存在空文件名 entry");
        }
        if (name.indexOf('\\') >= 0) {
            throw new IllegalArgumentException("非法路径（含反斜杠）: " + name);
        }
        if (name.startsWith("/") || name.startsWith("\\")) {
            throw new IllegalArgumentException("非法绝对路径: " + name);
        }
        // 逐段校验：拒绝任何 ".."（zip-slip）
        java.util.List<String> segs = new ArrayList<>();
        for (String part : name.split("/")) {
            if (part.isEmpty()) {
                continue;
            }
            if ("..".equals(part)) {
                throw new IllegalArgumentException("路径穿越被拒绝（含 ..）: " + name);
            }
            segs.add(part);
        }
        if (segs.isEmpty()) {
            throw new IllegalArgumentException("非法路径: " + name);
        }
        if (segs.size() > 2) {
            throw new IllegalArgumentException("文件层级过深（仅支持根目录或一层子目录）: " + name);
        }
        String basename = segs.get(segs.size() - 1);
        Matcher m = FILE_PATTERN.matcher(basename);
        if (!m.matches()) {
            throw new IllegalArgumentException("非法文件（仅支持 数字.in / 数字.out / 数字.ans）: " + name);
        }
        int idx = Integer.parseInt(m.group(1));
        boolean isIn = EXT_IN.equals(m.group(2));
        return new EntryInfo(idx, isIn);
    }

    /** 是否为交互器源码 entry（大小写不敏感，允许一层子目录）。含路径穿越则拒绝（映射 400）。 */
    private static boolean isInteractorEntry(String name) {
        if (name == null) {
            return false;
        }
        if (name.indexOf('\\') >= 0 || name.startsWith("/")) {
            throw new IllegalArgumentException("非法路径: " + name);
        }
        for (String part : name.split("/")) {
            if ("..".equals(part)) {
                throw new IllegalArgumentException("路径穿越被拒绝（含 ..）: " + name);
            }
        }
        String basename = name.substring(name.lastIndexOf('/') + 1);
        return INTERACTOR_PATTERN.matcher(basename).matches();
    }

    /** 是否为 checker 源码 entry（checker.cpp/.cc/.cxx，大小写不敏感，允许一层子目录）。含路径穿越则拒绝（映射 400）。 */
    private static boolean isCheckerEntry(String name) {
        if (name == null) {
            return false;
        }
        if (name.indexOf('\\') >= 0 || name.startsWith("/")) {
            throw new IllegalArgumentException("非法路径: " + name);
        }
        for (String part : name.split("/")) {
            if ("..".equals(part)) {
                throw new IllegalArgumentException("路径穿越被拒绝（含 ..）: " + name);
            }
        }
        String basename = name.substring(name.lastIndexOf('/') + 1);
        return CHECKER_PATTERN.matcher(basename).matches();
    }

    /** 是否为 grader 源码 entry（*_grader.cpp/.cc/.cxx 或 grader.cpp，大小写不敏感，允许一层子目录）。含路径穿越则拒绝。 */
    private static boolean isGraderEntry(String name) {
        if (name == null) {
            return false;
        }
        if (name.indexOf('\\') >= 0 || name.startsWith("/")) {
            throw new IllegalArgumentException("非法路径: " + name);
        }
        for (String part : name.split("/")) {
            if ("..".equals(part)) {
                throw new IllegalArgumentException("路径穿越被拒绝（含 ..）: " + name);
            }
        }
        String basename = name.substring(name.lastIndexOf('/') + 1);
        // 排除 interactor.cpp 和 checker.cpp（它们有自己的处理分支）
        String lower = basename.toLowerCase();
        if (lower.startsWith("interactor.") || lower.startsWith("checker.")) {
            return false;
        }
        return GRADER_PATTERN.matcher(basename).matches();
    }

    /** 是否为 scorer 源码 entry（scorer.cpp / *_scorer.cpp / e_*.cpp，大小写不敏感，允许一层子目录）。含路径穿越则拒绝。 */
    private static boolean isScorerEntry(String name) {
        if (name == null) {
            return false;
        }
        if (name.indexOf('\\') >= 0 || name.startsWith("/")) {
            throw new IllegalArgumentException("非法路径: " + name);
        }
        for (String part : name.split("/")) {
            if ("..".equals(part)) {
                throw new IllegalArgumentException("路径穿越被拒绝（含 ..）: " + name);
            }
        }
        String basename = name.substring(name.lastIndexOf('/') + 1);
        // 排除已知的其他源码文件（它们有自己的处理分支）
        String lower = basename.toLowerCase();
        if (lower.startsWith("interactor.") || lower.startsWith("checker.")) {
            return false;
        }
        // 排除 grader 源文件（grader 有自己的处理分支）
        if (lower.contains("_grader") || lower.equals("grader.cpp")
                || lower.equals("grader.cc") || lower.equals("grader.cxx")) {
            return false;
        }
        return SCORER_PATTERN.matcher(basename).matches();
    }

    /** 是否为头文件 entry（*.h / *.hpp / *.hxx，大小写不敏感，允许一层子目录）。含路径穿越则拒绝。 */
    private static boolean isHeaderEntry(String name) {
        if (name == null) {
            return false;
        }
        if (name.indexOf('\\') >= 0 || name.startsWith("/")) {
            throw new IllegalArgumentException("非法路径: " + name);
        }
        for (String part : name.split("/")) {
            if ("..".equals(part)) {
                throw new IllegalArgumentException("路径穿越被拒绝（含 ..）: " + name);
            }
        }
        String basename = name.substring(name.lastIndexOf('/') + 1);
        String lower = basename.toLowerCase();
        return lower.endsWith(".h") || lower.endsWith(".hpp") || lower.endsWith(".hxx");
    }

    /** 读单个 entry 内容，强制 20MB 单文件上限（zip 炸弹保护）。 */
    private static byte[] readEntryFromZipFile(java.util.zip.ZipFile zf, java.util.zip.ZipEntry entry)
            throws IOException {
        long declared = entry.getSize();
        if (declared > MAX_FILE_BYTES) {
            throw new IllegalArgumentException("单个文件超过 20MB 上限: " + entry.getName());
        }
        ByteArrayOutputStream bos = new ByteArrayOutputStream(
                (int) Math.min(declared > 0 ? declared : 8192, 8192));
        byte[] buf = new byte[8192];
        long total = 0;
        int n;
        try (java.io.InputStream is = zf.getInputStream(entry)) {
            while ((n = is.read(buf)) != -1) {
                total += n;
                if (total > MAX_FILE_BYTES) {
                    throw new IllegalArgumentException("单个文件超过 20MB 上限: " + entry.getName());
                }
                bos.write(buf, 0, n);
            }
        }
        return bos.toByteArray();
    }
}
