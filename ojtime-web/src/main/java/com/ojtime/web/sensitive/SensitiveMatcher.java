package com.ojtime.web.sensitive;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Aho-Corasick 多模式匹配自动机（阶段「敏感词过滤 + 自动禁言」）。
 *
 * <p>词库构建一次，之后 {@link #matchAll(String)} 只读、可并发调用（无内部可变状态）。</p>
 *
 * <p>匹配在<b>归一化后的文本</b>上进行（见 {@link SensitiveNormalizer}）；返回的
 * {@link Match#start()}/{@link Match#end()} 为归一化文本的下标，调用方可借助
 * {@link SensitiveNormalizer.Normalized#map()} 映射回原文位置。</p>
 */
public final class SensitiveMatcher {

    /**
     * 一次命中：在待匹配文本中的 [start, end) 区段，命中的是第 patternIndex 个模式。
     */
    public record Match(int start, int end, int patternIndex) {
    }

    private final List<Map<Character, Integer>> gotoMap;
    private final int[] fail;
    private final List<List<Integer>> out;
    private final List<String> patterns;

    private SensitiveMatcher(List<Map<Character, Integer>> gotoMap,
                             int[] fail,
                             List<List<Integer>> out,
                             List<String> patterns) {
        this.gotoMap = gotoMap;
        this.fail = fail;
        this.out = out;
        this.patterns = patterns;
    }

    public static SensitiveMatcher build(List<String> patterns) {
        List<String> pats = patterns == null ? List.of() : patterns;
        List<Map<Character, Integer>> g = new ArrayList<>();
        List<List<Integer>> out = new ArrayList<>();
        g.add(new HashMap<>());
        out.add(new ArrayList<>());

        for (int idx = 0; idx < pats.size(); idx++) {
            String p = pats.get(idx);
            if (p == null || p.isEmpty()) {
                continue;
            }
            int cur = 0;
            for (int i = 0; i < p.length(); i++) {
                char c = p.charAt(i);
                Map<Character, Integer> m = g.get(cur);
                Integer nxt = m.get(c);
                if (nxt == null) {
                    nxt = g.size();
                    g.add(new HashMap<>());
                    out.add(new ArrayList<>());
                    m.put(c, nxt);
                }
                cur = nxt;
            }
            out.get(cur).add(idx);
        }

        int n = g.size();
        int[] fail = new int[n];
        Deque<Integer> queue = new ArrayDeque<>();
        for (Map.Entry<Character, Integer> e : g.get(0).entrySet()) {
            fail[e.getValue()] = 0;
            queue.add(e.getValue());
        }
        while (!queue.isEmpty()) {
            int u = queue.poll();
            // 合并 fail 链的输出（保证「后缀是模式」也能命中）
            out.get(u).addAll(out.get(fail[u]));
            for (Map.Entry<Character, Integer> e : g.get(u).entrySet()) {
                char c = e.getKey();
                int v = e.getValue();
                int f = fail[u];
                while (f != 0 && !g.get(f).containsKey(c)) {
                    f = fail[f];
                }
                Integer t = g.get(f).get(c);
                fail[v] = (t != null && t != v) ? t : 0;
                queue.add(v);
            }
        }
        return new SensitiveMatcher(g, fail, out, pats);
    }

    /** 返回全部命中（含重叠 / 重复前缀；不做去重，由调用方按需处理）。 */
    public List<Match> matchAll(String text) {
        List<Match> res = new ArrayList<>();
        if (text == null || text.isEmpty()) {
            return res;
        }
        int cur = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            while (cur != 0 && !gotoMap.get(cur).containsKey(c)) {
                cur = fail[cur];
            }
            Integer nxt = gotoMap.get(cur).get(c);
            cur = nxt != null ? nxt : 0;
            for (int pid : out.get(cur)) {
                String p = patterns.get(pid);
                if (p == null || p.isEmpty()) {
                    continue;
                }
                int end = i + 1;
                int start = end - p.length();
                if (start >= 0) {
                    res.add(new Match(start, end, pid));
                }
            }
        }
        return res;
    }

    public int patternCount() {
        return patterns.size();
    }

    public String pattern(int i) {
        return patterns.get(i);
    }
}
