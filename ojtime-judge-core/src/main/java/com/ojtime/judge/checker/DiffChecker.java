package com.ojtime.judge.checker;

import java.util.ArrayList;
import java.util.List;

/**
 * 默认文本比对器（diff）。
 *
 * <p>默认 trim 模式：逐行比对，忽略每行行首/行尾空白，忽略文件末尾多余空行。
 * 支持切换精确模式（exact），此时不做任何归一化，逐字节比对。</p>
 */
public class DiffChecker {

    /** 描述里单行内容展示的最大字符数（超出截断），避免长输出刷屏。 */
    static final int MAX_LINE_DISPLAY = 80;

    private final boolean exact;

    /**
     * 构造默认（trim 模式）比对器。
     */
    public DiffChecker() {
        this(false);
    }

    /**
     * @param exact true 为精确模式（逐字节），false 为 trim 模式（忽略行首尾空白与末尾空行）
     */
    public DiffChecker(boolean exact) {
        this.exact = exact;
    }

    /**
     * 比对标准输出与实际输出。
     *
     * @param expected 标准答案内容
     * @param actual   学生程序实际输出
     * @return true 表示判为一致（AC）
     */
    public boolean compare(String expected, String actual) {
        if (expected == null) {
            expected = "";
        }
        if (actual == null) {
            actual = "";
        }
        if (exact) {
            return expected.equals(actual);
        }
        return normalize(expected).equals(normalize(actual));
    }

    /**
     * 生成人类可读、具体的差异描述（WA 时用于测试点信息），指出<b>第一处</b>不一致。
     *
     * <p>trim 模式按归一化行（去行首尾空白、去末尾空行）定位差异；exact 模式逐字节，
     * 描述里会注明是精确比对。返回文案示例：
     * <ul>
     *   <li>行数不同：{@code 第 3 行不一致：期望 `8`，实际（无此行）（你的输出共 2 行，标准答案 3 行）}</li>
     *   <li>内容不同：{@code 第 1 行不一致：期望 `3 5`，实际 `3  5`（空白数量不同）}</li>
     *   <li>实际为空：{@code 第 1 行不一致：期望 `8`，实际（无输出）}</li>
     *   <li>期望为空：{@code 第 1 行不一致：期望（无输出），实际 `xxx`}</li>
     * </ul>
     * 行号从 1 开始，单行内容超过 {@link #MAX_LINE_DISPLAY} 字符会被截断。</p>
     *
     * @param expected 标准答案内容（可为 null）
     * @param actual   学生程序实际输出（可为 null）
     * @return 具体的中文差异描述；两者一致时返回 {@code null}。此方法绝不抛异常。
     */
    public String describeDiff(String expected, String actual) {
        try {
            String e = expected == null ? "" : expected;
            String a = actual == null ? "" : actual;
            if (compare(e, a)) {
                return null;
            }
            List<String> eLines = compareLines(e);
            List<String> aLines = compareLines(a);

            int common = Math.min(eLines.size(), aLines.size());
            int diff = -1;
            for (int i = 0; i < common; i++) {
                if (!eLines.get(i).equals(aLines.get(i))) {
                    diff = i;
                    break;
                }
            }
            if (diff < 0) {
                // 公共前缀一致，差异只在于行数（某一方更长）
                diff = common;
            }
            int lineNo = diff + 1;
            String eLine = diff < eLines.size() ? eLines.get(diff) : null;
            String aLine = diff < aLines.size() ? aLines.get(diff) : null;

            StringBuilder sb = new StringBuilder();
            sb.append("第 ").append(lineNo).append(" 行不一致：期望")
              .append(lineFragment(eLine, aLine, e))
              .append("，实际")
              .append(lineFragment(aLine, eLine, a));

            boolean eitherEmpty = e.isEmpty() || a.isEmpty();
            boolean bothPresent = eLine != null && aLine != null;
            if (!eitherEmpty && eLines.size() != aLines.size()) {
                sb.append("（你的输出共 ").append(aLines.size())
                  .append(" 行，标准答案 ").append(eLines.size()).append(" 行）");
            } else if (!eitherEmpty && bothPresent
                    && collapseWhitespace(eLine).equals(collapseWhitespace(aLine))) {
                sb.append("（空白数量不同）");
            }
            if (exact) {
                sb.append("（精确比对：不忽略空白与空行）");
            }
            return sb.toString();
        } catch (RuntimeException ex) {
            // describeDiff 只产出文案，绝不因描述逻辑影响判题结论
            return "输出与标准答案不一致";
        }
    }

    /**
     * trim 模式归一化：拆行 → 每行去首尾空白 → 去掉末尾空行。
     */
    private static String normalize(String s) {
        return String.join("\n", normalizeLines(s));
    }

    /** 归一化后的行列表（trim 模式）：去行首尾空白、去 CR、去末尾空行。 */
    private static List<String> normalizeLines(String s) {
        List<String> lines = new ArrayList<>();
        for (String line : s.split("\n", -1)) {
            if (line.endsWith("\r")) {
                line = line.substring(0, line.length() - 1);
            }
            lines.add(line.trim());
        }
        while (!lines.isEmpty() && lines.get(lines.size() - 1).isEmpty()) {
            lines.remove(lines.size() - 1);
        }
        return lines;
    }

    /**
     * 按当前比对模式取用于定位差异的行列表。
     *
     * <p>trim 模式返回归一化行；exact 模式返回逐字节的原始行（保留 CR 与空白、保留末尾空行），
     * 与 {@link #compare} 的逐字节语义一致。</p>
     */
    private List<String> compareLines(String s) {
        if (!exact) {
            return normalizeLines(s);
        }
        List<String> lines = new ArrayList<>();
        for (String line : s.split("\n", -1)) {
            lines.add(line);
        }
        return lines;
    }

    /**
     * 渲染某一行的展示片段。
     *
     * <p>整份输出为空 →（无输出），该行不存在 →（无此行），空行 →（空行）；
     * 具体内容用反引号包裹并在前面留一个空格（如 “ `8`”），使 “期望 `8`” 读起来自然，
     * 而括号类提示紧贴（如 “期望（无输出）”）。</p>
     *
     * @param line  当前行内容（可为 null 表示不存在）
     * @param other 对侧同位置行（用于把长行截断窗口对准差异处，可为 null）
     * @param whole 该侧完整输出文本（用于区分 “整体无输出” 与 “此行缺失”）
     */
    private static String lineFragment(String line, String other, String whole) {
        if (whole.isEmpty()) {
            return "（无输出）";
        }
        if (line == null) {
            return "（无此行）";
        }
        if (line.isEmpty()) {
            return "（空行）";
        }
        return " `" + truncateLine(line, other) + "`";
    }

    /**
     * 单行展示截断：内容不长时原样返回；较长时截断到 {@link #MAX_LINE_DISPLAY} 字符。
     *
     * <p>若与对侧行的共同前缀已经超过展示窗口（差异在很后面），则把窗口起点后移
     * 到差异附近，并用省略号标出被省略部分，避免两侧截断后看起来一模一样。</p>
     */
    private static String truncateLine(String s, String other) {
        if (s.length() <= MAX_LINE_DISPLAY) {
            return s;
        }
        int prefix = commonPrefixLength(s, other);
        if (prefix < MAX_LINE_DISPLAY) {
            return s.substring(0, MAX_LINE_DISPLAY) + "...";
        }
        int start = Math.max(0, prefix - 20);
        int end = Math.min(s.length(), start + MAX_LINE_DISPLAY);
        return (start > 0 ? "..." : "") + s.substring(start, end) + (end < s.length() ? "..." : "");
    }

    /** 两侧行（可为 null）的共同前缀长度。 */
    private static int commonPrefixLength(String a, String b) {
        if (a == null || b == null) {
            return 0;
        }
        int n = Math.min(a.length(), b.length());
        int i = 0;
        while (i < n && a.charAt(i) == b.charAt(i)) {
            i++;
        }
        return i;
    }

    /** 把连续空白折叠成单个空格，用于判断“仅空白数量不同”。 */
    private static String collapseWhitespace(String s) {
        return s.replaceAll("\\s+", " ").trim();
    }
}
