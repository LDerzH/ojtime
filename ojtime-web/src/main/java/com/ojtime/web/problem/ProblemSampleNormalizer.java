package com.ojtime.web.problem;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 题目题面样例代码块自动归一化：
 * 将常见的非规范样例写法统一为成对的 ```input1 / ```output1、```input2 / ```output2 ...
 *
 * <ul>
 *   <li>重复编号（如多个 ```input1 / ```output1）：数量成对时按出现顺序重编号为 1..K。</li>
 *   <li>无编号（```input / ```output）：数量成对时按出现顺序编号为 1..K。</li>
 *   <li>裸代码块（```）：前 5 行内最近的非空行匹配样例输入/输出标题且数量成对时，仅替换匹配到的块。</li>
 * </ul>
 *
 * <p>保留原始缩进、围栏字符与换行符（LF/CRLF）；输入/输出数量不匹配或已规范时原样返回，避免误改。</p>
 */
final class ProblemSampleNormalizer {

    private static final Pattern FENCE_RE = Pattern.compile("^([ \\t]*)(`{3,}|~{3,})([^\\r\\n]*)(\\r?\\n?)$");
    private static final Pattern NUM_IO_RE = Pattern.compile("^(input|output)(\\d+)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern UNNUM_IO_RE = Pattern.compile("^(input|output)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern LINE_SPLIT_RE = Pattern.compile("(?<=\\n)");

    private static final Pattern IN_HEADING_RE = Pattern.compile(
            "(样例\\s*\\d*\\s*输入|输入样例|样例输入|^#{1,6}\\s*输入(\\s*#?\\s*\\d+)?\\s*$|^#{1,6}\\s*input(\\s*#?\\s*\\d+)?\\s*$|^(\\*{2})?输入(\\s*#?\\s*\\d+)?[：:](\\*{2})?\\s*$|Sample\\s+Input)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern OUT_HEADING_RE = Pattern.compile(
            "(样例\\s*\\d*\\s*输出|输出样例|样例输出|^#{1,6}\\s*输出(\\s*#?\\s*\\d+)?\\s*$|^#{1,6}\\s*output(\\s*#?\\s*\\d+)?\\s*$|^(\\*{2})?输出(\\s*#?\\s*\\d+)?[：:](\\*{2})?\\s*$|Sample\\s+Output)",
            Pattern.CASE_INSENSITIVE);

    private record FenceBlock(int lineIdx, String indent, String marker, String info, String eol, String prevLine, int num) {
    }

    private ProblemSampleNormalizer() {
    }

    static String normalize(String content) {
        if (content == null || content.isEmpty()) {
            return content;
        }
        String[] lines = LINE_SPLIT_RE.split(content, -1);
        List<FenceBlock> blocks = new ArrayList<>();
        boolean inFence = false;
        char fenceChar = 0;
        int fenceLen = 0;

        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            if (line.isEmpty()) {
                continue;
            }
            Matcher m = FENCE_RE.matcher(line);
            if (!inFence) {
                if (m.matches()) {
                    String indent = m.group(1);
                    String marker = m.group(2);
                    String info = m.group(3).trim();
                    String eol = m.group(4);
                    String prev = findNearestNonEmptyPrev(lines, i);
                    blocks.add(new FenceBlock(i, indent, marker, info, eol, prev, -1));
                    inFence = true;
                    fenceChar = marker.charAt(0);
                    fenceLen = marker.length();
                }
            } else {
                if (m.matches()
                        && m.group(2).charAt(0) == fenceChar
                        && m.group(2).length() >= fenceLen
                        && m.group(3).trim().isEmpty()) {
                    inFence = false;
                }
            }
        }

        List<FenceBlock> numberedIn = new ArrayList<>();
        List<FenceBlock> numberedOut = new ArrayList<>();
        List<FenceBlock> unnumIn = new ArrayList<>();
        List<FenceBlock> unnumOut = new ArrayList<>();
        List<FenceBlock> bare = new ArrayList<>();

        for (FenceBlock b : blocks) {
            String first = b.info.isEmpty() ? "" : b.info.split("\\s+", 2)[0];
            Matcher mNum = NUM_IO_RE.matcher(first);
            if (mNum.matches()) {
                String kind = mNum.group(1).toLowerCase(Locale.ROOT);
                int num = Integer.parseInt(mNum.group(2));
                FenceBlock nb = new FenceBlock(b.lineIdx, b.indent, b.marker, b.info, b.eol, b.prevLine, num);
                if ("input".equals(kind)) {
                    numberedIn.add(nb);
                } else {
                    numberedOut.add(nb);
                }
            } else if (UNNUM_IO_RE.matcher(first).matches()) {
                if ("input".equalsIgnoreCase(first)) {
                    unnumIn.add(b);
                } else {
                    unnumOut.add(b);
                }
            } else if (b.info.isEmpty()) {
                bare.add(b);
            }
        }

        // Case 1: duplicate numbered inputN/outputN
        if (!numberedIn.isEmpty() || !numberedOut.isEmpty()) {
            boolean hasDup = hasDuplicateNums(numberedIn) || hasDuplicateNums(numberedOut);
            if (hasDup && !numberedIn.isEmpty() && numberedIn.size() == numberedOut.size()) {
                return applyPairs(lines, numberedIn, numberedOut);
            }
            return content;
        }

        // Case 2: unnumbered input/output
        if (!unnumIn.isEmpty() || !unnumOut.isEmpty()) {
            if (!unnumIn.isEmpty() && unnumIn.size() == unnumOut.size()) {
                return applyPairs(lines, unnumIn, unnumOut);
            }
            return content;
        }

        // Case 3: bare fences preceded by sample input/output headings
        List<FenceBlock> matchedIn = new ArrayList<>();
        List<FenceBlock> matchedOut = new ArrayList<>();
        for (FenceBlock b : bare) {
            boolean isIn = IN_HEADING_RE.matcher(b.prevLine).find();
            boolean isOut = OUT_HEADING_RE.matcher(b.prevLine).find();
            if (isIn && !isOut) {
                matchedIn.add(b);
            } else if (isOut && !isIn) {
                matchedOut.add(b);
            }
        }
        if (!matchedIn.isEmpty() && matchedIn.size() == matchedOut.size()) {
            return applyPairs(lines, matchedIn, matchedOut);
        }
        return content;
    }

    private static String findNearestNonEmptyPrev(String[] lines, int idx) {
        int limit = Math.max(-1, idx - 6);
        for (int j = idx - 1; j > limit; j--) {
            String trimmed = lines[j].trim();
            if (!trimmed.isEmpty()) {
                return trimmed;
            }
        }
        return "";
    }

    private static boolean hasDuplicateNums(List<FenceBlock> blocks) {
        Set<Integer> seen = new HashSet<>();
        for (FenceBlock b : blocks) {
            if (!seen.add(b.num)) {
                return true;
            }
        }
        return false;
    }

    private static String applyPairs(String[] lines, List<FenceBlock> inputs, List<FenceBlock> outputs) {
        for (int i = 0; i < inputs.size(); i++) {
            FenceBlock b = inputs.get(i);
            lines[b.lineIdx] = b.indent + b.marker + "input" + (i + 1) + b.eol;
        }
        for (int i = 0; i < outputs.size(); i++) {
            FenceBlock b = outputs.get(i);
            lines[b.lineIdx] = b.indent + b.marker + "output" + (i + 1) + b.eol;
        }
        StringBuilder sb = new StringBuilder();
        for (String line : lines) {
            sb.append(line);
        }
        return sb.toString();
    }
}
