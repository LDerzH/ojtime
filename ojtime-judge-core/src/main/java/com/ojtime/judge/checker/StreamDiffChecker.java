package com.ojtime.judge.checker;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;

/**
 * 流式文本比对器（trim 口径，与 {@link DiffChecker} 默认模式<b>完全一致</b>，
 * 但<b>不把整份内容读入内存</b>，可判超大输出/答案）。
 *
 * <p>口径（与 DiffChecker.normalizeLines 一致）：</p>
 * <ul>
 *   <li>按 {@code \n} 拆分；每行先去行末 {@code \r}，再 {@code trim()}（去行首尾空白，空白 = 码点 ≤ 0x20）。</li>
 *   <li>仅去掉<b>文末</b>空行（保留行首/行间空行）。</li>
 *   <li>逐行比较，行序一致即相等。</li>
 * </ul>
 *
 * <p>内存：每次仅持有一行（正常题目行短，与文件总大小无关）。</p>
 */
public final class StreamDiffChecker {

    /** 描述里单行展示最大字符数（与 DiffChecker.MAX_LINE_DISPLAY 对齐）。 */
    private static final int MAX_LINE_DISPLAY = 80;

    private StreamDiffChecker() {
    }

    /** 流式判断两份内容（trim 口径）是否一致。 */
    public static boolean equalStreams(InputStream expected, InputStream actual) throws IOException {
        try (LineReader re = new LineReader(expected);
             LineReader ra = new LineReader(actual)) {
            long[] blanksE = new long[1];
            long[] blanksA = new long[1];
            while (true) {
                blanksE[0] = 0;
                String eContent = nextContentLine(re, blanksE);
                blanksA[0] = 0;
                String aContent = nextContentLine(ra, blanksA);
                boolean ee = eContent == null;
                boolean ae = aContent == null;
                if (ee && ae) {
                    return true;
                }
                if (ee != ae) {
                    // 一方已无非空行，另一方仍有 → 不等
                    return false;
                }
                if (!eContent.equals(aContent)) {
                    return false;
                }
                if (blanksE[0] != blanksA[0]) {
                    // 两非空行之间的空行数不同 → 不等
                    return false;
                }
            }
        }
    }

    /** 便捷：比较两个文件（trim 口径）。 */
    public static boolean equalFiles(Path expected, Path actual) throws IOException {
        try (InputStream e = Files.newInputStream(expected);
             InputStream a = Files.newInputStream(actual)) {
            return equalStreams(e, a);
        }
    }

    /** 读到下一个非空行；沿途的空行计入 counter[0]（到 EOF 仍无 → null，尾部空行自然丢弃）。 */
    private static String nextContentLine(LineReader r, long[] counter) throws IOException {
        String line;
        while ((line = r.readLine()) != null) {
            if (line.isEmpty()) {
                counter[0]++;
            } else {
                return line;
            }
        }
        return null;
    }

    /**
     * 流式生成差异描述（WA 用）；两者一致返回 null。文案风格对齐 {@link DiffChecker#describeDiff}。
     */
    public static String describeFiles(Path expected, Path actual) {
        try {
            long[] counts = new long[2]; // [0]=期望行数, [1]=实际行数
            String[] diff = firstDifference(expected, actual, counts);
            if (diff == null) {
                return null;
            }
            long linesE = counts[0];
            long linesA = counts[1];
            StringBuilder sb = new StringBuilder();
            sb.append("第 ").append(diff[0]).append(" 行不一致：期望")
              .append(fragment(diff[1]))
              .append("，实际")
              .append(fragment(diff[2]));
            if (linesE != linesA) {
                sb.append("（你的输出共 ").append(linesA)
                  .append(" 行，标准答案 ").append(linesE).append(" 行）");
            }
            return sb.toString();
        } catch (Exception ex) {
            return "输出与标准答案不一致";
        }
    }

    /**
     * 找第一处差异（归一化行，含文末空行处理），返回 [行号, 期望行, 实际行]（不存在为 null）；
     * 同时回填两侧归一化行数。为定位差异允许在 WA 时多读，正常题行数有限。
     */
    private static String[] firstDifference(Path expected, Path actual, long[] counts) throws IOException {
        try (LineReader re = new LineReader(Files.newInputStream(expected));
             LineReader ra = new LineReader(Files.newInputStream(actual))) {
            // 收集归一化行（去文末空行）：滞后提交连续空行
            Long idx = null;
            String dE = null;
            String dA = null;
            int lineNo = 0;
            long pendingBlankE = 0;
            long pendingBlankA = 0;
            long committedE = 0;
            long committedA = 0;
            String eLine;
            String aLine;
            // 用直接逐行（原始行，含空行）比较来定位第一处不同行更直观，同时统计归一化行数
            while (true) {
                eLine = re.readLine();
                aLine = ra.readLine();
                if (eLine == null && aLine == null) {
                    break;
                }
                lineNo++;
                // 统计归一化行数（剔除文末空行：用一个"滞后"计数）
                if (eLine != null) {
                    if (eLine.isEmpty()) pendingBlankE++; else { committedE += pendingBlankE + 1; pendingBlankE = 0; }
                }
                if (aLine != null) {
                    if (aLine.isEmpty()) pendingBlankA++; else { committedA += pendingBlankA + 1; pendingBlankA = 0; }
                }
                if (dE == null && dA == null && !Objects.equals(eLine, aLine)) {
                    idx = (long) lineNo;
                    dE = eLine;
                    dA = aLine;
                }
            }
            counts[0] = committedE;
            counts[1] = committedA;
            if (idx == null) {
                return null;
            }
            return new String[]{ String.valueOf(idx), dE, dA };
        }
    }

    private static String fragment(String line) {
        if (line == null) {
            return "（无此行）";
        }
        if (line.isEmpty()) {
            return "（空行）";
        }
        String s = line.length() <= MAX_LINE_DISPLAY ? line : line.substring(0, MAX_LINE_DISPLAY) + "...";
        return " `" + s + "`";
    }

    /** 行读取器：按 \n 拆行、去行末 \r、trim；空行归一为 ""。 */
    static final class LineReader implements AutoCloseable {
        final BufferedReader br;

        LineReader(InputStream in) {
            this.br = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8), 1 << 16);
        }

        String readLine() throws IOException {
            String l = br.readLine();
            if (l == null) {
                return null;
            }
            if (l.endsWith("\r")) {
                l = l.substring(0, l.length() - 1);
            }
            return l.trim();
        }

        @Override
        public void close() throws IOException {
            br.close();
        }
    }
}
