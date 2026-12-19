package com.ojtime.judge.sandbox;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.regex.Pattern;

/** The same numeric files must be seen by the picker, submission guard and sandbox. */
public final class TestCaseFiles {
    private static final Pattern CASE = Pattern.compile("([0-9]+)\\.(in|out|ans)");
    private TestCaseFiles() {}

    public record Pair(int index, Path input, Path answer) {}
    public record Inventory(List<Pair> pairs, String issue) {
        public String checkCount(Integer declared) {
            if (issue != null) return issue;
            if (declared == null || declared < 1) return "未登记测试点数量";
            return declared == pairs.size() ? null : "登记 " + declared + " 组，实际 " + pairs.size() + " 组";
        }
    }

    /** Preserve .out precedence over .ans, ignore package metadata, and never read answer contents here. */
    public static Inventory scan(Path dir) {
        if (dir == null || !Files.isDirectory(dir)) return new Inventory(List.of(), "测试数据目录不存在");
        var inputs = new TreeMap<Integer, Path>();
        var answers = new TreeMap<Integer, Path>();
        String issue = null;
        try (var stream = Files.list(dir)) {
            for (Path file : stream.sorted().toList()) {
                var match = CASE.matcher(file.getFileName().toString());
                if (!match.matches()) continue;
                int index;
                try {
                    index = Integer.parseInt(match.group(1));
                } catch (NumberFormatException invalid) {
                    issue = "测试点编号超出范围";
                    continue;
                }
                if (!Files.isRegularFile(file) || !Files.isReadable(file)) {
                    issue = "第 " + index + " 组文件不可读";
                    continue;
                }
                String ext = match.group(2);
                if ("in".equals(ext)) {
                    if (inputs.putIfAbsent(index, file) != null) issue = "第 " + index + " 组输入编号重复";
                } else if (!match.group(1).equals(Integer.toString(index))) {
                    issue = "第 " + index + " 组答案文件编号含前导零";
                } else if ("out".equals(ext)) {
                    answers.put(index, file);
                } else {
                    answers.putIfAbsent(index, file);
                }
            }
        } catch (IOException | UncheckedIOException | SecurityException e) {
            return new Inventory(List.of(), "测试数据目录无法读取");
        }
        List<Pair> pairs = new ArrayList<>();
        for (var input : inputs.entrySet()) {
            var answer = answers.remove(input.getKey());
            if (answer != null) pairs.add(new Pair(input.getKey(), input.getValue(), answer));
            else if (issue == null) issue = "第 " + input.getKey() + " 组缺少答案";
        }
        if (issue == null && !answers.isEmpty()) issue = "第 " + answers.firstKey() + " 组缺少输入";
        if (pairs.isEmpty() && issue == null) issue = "没有可判分的测试点";
        return new Inventory(List.copyOf(pairs), issue);
    }
}
