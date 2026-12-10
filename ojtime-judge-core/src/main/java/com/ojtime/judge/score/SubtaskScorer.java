package com.ojtime.judge.score;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 子任务计分器（阶段66）：给定「每个测试点的得分」与「子任务配置」，按组计算各子任务得分。
 *
 * <p><b>计分规则（站长确认）</b>：</p>
 * <ol>
 *   <li>每个子任务得分 = 依 {@code type} 聚合组内各点的<b>得分</b>（AC 得该点满分，其余 0）：
 *       {@code sum}=各点得分之和 / {@code min}=组内最低点得分 / {@code max}=组内最高点得分。</li>
 *   <li>子任务得分不超过该子任务 {@code score}（取 min 封顶）。</li>
 *   <li>{@code if} 依赖：仅当<b>全部</b>前置子任务都<b>满分</b>时本子任务才计分，否则得 0。</li>
 *   <li>题目得分 = Σ 各已计分子任务得分。</li>
 * </ol>
 *
 * <p><b>求值顺序</b>：先按依赖做拓扑排序（无依赖组先算），逐层推进；成环的部分因依赖
 * 无法满足而全部得 0（保存前应由 web 侧 {@code SubtaskSupport#validate} 拒绝成环，此处
 * 仅保证判题侧健壮不崩）。依赖了<b>不存在</b>的子任务 id 时，该子任务视为依赖未满足（得 0）。</p>
 *
 * <p>本类纯 Java、零依赖，<b>仅在显式配置了子任务时</b>才改变计分；未配置时调用方应完全走
 * 阶段62 的「按测试点给分」默认逻辑（见 {@link CaseScoreAllocator}）。</p>
 */
public final class SubtaskScorer {

    private SubtaskScorer() {
    }

    /** 单个子任务的计分结果。 */
    public static final class SubtaskScore {

        private final String id;
        private final int score;
        private final int maxScore;
        private final boolean eligible;

        public SubtaskScore(String id, int score, int maxScore, boolean eligible) {
            this.id = id;
            this.score = score;
            this.maxScore = maxScore;
            this.eligible = eligible;
        }

        public String getId() {
            return id;
        }

        /** 该子任务实际得分（已封顶，&le; {@link #getMaxScore()}）。 */
        public int getScore() {
            return score;
        }

        /** 该子任务满分（= 配置的 score，负数按 0）。 */
        public int getMaxScore() {
            return maxScore;
        }

        /** 前置依赖是否满足（false 表示因依赖未满分而得 0）。 */
        public boolean isEligible() {
            return eligible;
        }

        @Override
        public String toString() {
            return "SubtaskScore{id=" + id + ", score=" + score + ", max=" + maxScore
                    + ", eligible=" + eligible + '}';
        }
    }

    /**
     * 子任务依赖是否成环（忽略指向未知 id 的依赖）。空/单元素列表恒为 false。
     */
    public static boolean hasCycle(List<SubtaskConfig> subtasks) {
        if (subtasks == null || subtasks.isEmpty()) {
            return false;
        }
        Map<String, SubtaskConfig> byId = index(subtasks);
        Map<String, Integer> indegree = new HashMap<>();
        Map<String, List<String>> adj = new HashMap<>();
        for (SubtaskConfig s : subtasks) {
            if (s == null || s.getId() == null) {
                continue;
            }
            indegree.putIfAbsent(s.getId(), 0);
        }
        for (SubtaskConfig s : subtasks) {
            if (s == null || s.getId() == null) {
                continue;
            }
            for (String dep : s.dependencies()) {
                if (dep == null || !byId.containsKey(dep) || dep.equals(s.getId())) {
                    continue;
                }
                adj.computeIfAbsent(dep, k -> new ArrayList<>()).add(s.getId());
                indegree.merge(s.getId(), 1, Integer::sum);
            }
        }
        Deque<String> queue = new ArrayDeque<>();
        for (Map.Entry<String, Integer> e : indegree.entrySet()) {
            if (e.getValue() == 0) {
                queue.add(e.getKey());
            }
        }
        int seen = 0;
        while (!queue.isEmpty()) {
            String cur = queue.poll();
            seen++;
            for (String next : adj.getOrDefault(cur, List.of())) {
                if (indegree.merge(next, -1, Integer::sum) == 0) {
                    queue.add(next);
                }
            }
        }
        return seen < indegree.size();
    }

    /**
     * 计算各子任务得分。
     *
     * @param subtasks     子任务配置；null / 空 → 返回空列表（调用方应回退默认逻辑）
     * @param earnedByCase 每个测试点（1 起的序号）的得分；缺失按 0 处理
     * @return 与 {@code subtasks} 同序的计分结果
     */
    public static List<SubtaskScore> compute(List<SubtaskConfig> subtasks, Map<Integer, Integer> earnedByCase) {
        if (subtasks == null || subtasks.isEmpty()) {
            return List.of();
        }
        Map<Integer, Integer> earned = earnedByCase == null ? Map.of() : earnedByCase;
        Map<String, SubtaskConfig> byId = index(subtasks);
        List<SubtaskConfig> ordered = topoOrder(subtasks, byId);
        Map<String, SubtaskScore> computed = new HashMap<>();
        for (SubtaskConfig s : ordered) {
            if (s == null || s.getId() == null) {
                continue;
            }
            int max = Math.max(0, s.getScore());
            boolean eligible = true;
            for (String dep : s.dependencies()) {
                SubtaskScore d = dep == null ? null : computed.get(dep);
                if (d == null || !d.eligible || d.score < d.maxScore) {
                    eligible = false;
                    break;
                }
            }
            if (!eligible) {
                computed.put(s.getId(), new SubtaskScore(s.getId(), 0, max, false));
                continue;
            }
            int got = Math.max(0, Math.min(rawScore(s, earned), max));
            computed.put(s.getId(), new SubtaskScore(s.getId(), got, max, true));
        }
        // 按输入顺序返回；成环未求值的按依赖未满足（0 分）补齐
        List<SubtaskScore> out = new ArrayList<>(subtasks.size());
        for (SubtaskConfig s : subtasks) {
            String id = s == null ? null : s.getId();
            SubtaskScore r = id == null ? null : computed.get(id);
            if (r == null) {
                int max = s == null ? 0 : Math.max(0, s.getScore());
                r = new SubtaskScore(id, 0, max, false);
            }
            out.add(r);
        }
        return out;
    }

    /** 按 type 聚合组内各点得分（未封顶）。 */
    private static int rawScore(SubtaskConfig s, Map<Integer, Integer> earned) {
        List<Integer> cases = s.caseIndices();
        if (cases.isEmpty()) {
            return 0;
        }
        String type = s.getType();
        if (SubtaskConfig.TYPE_MIN.equals(type)) {
            int min = Integer.MAX_VALUE;
            for (Integer c : cases) {
                min = Math.min(min, c == null ? 0 : earned.getOrDefault(c, 0));
            }
            return min == Integer.MAX_VALUE ? 0 : min;
        }
        if (SubtaskConfig.TYPE_MAX.equals(type)) {
            int max = 0;
            for (Integer c : cases) {
                max = Math.max(max, c == null ? 0 : earned.getOrDefault(c, 0));
            }
            return max;
        }
        int sum = 0;
        for (Integer c : cases) {
            sum += c == null ? 0 : earned.getOrDefault(c, 0);
        }
        return sum;
    }

    /** 拓扑排序：无依赖在先；成环节点按输入顺序追加到末尾（其依赖必然无法满足）。 */
    private static List<SubtaskConfig> topoOrder(List<SubtaskConfig> subtasks, Map<String, SubtaskConfig> byId) {
        Map<String, Integer> indegree = new HashMap<>();
        Map<String, List<String>> adj = new HashMap<>();
        for (SubtaskConfig s : subtasks) {
            if (s != null && s.getId() != null) {
                indegree.putIfAbsent(s.getId(), 0);
            }
        }
        for (SubtaskConfig s : subtasks) {
            if (s == null || s.getId() == null) {
                continue;
            }
            for (String dep : s.dependencies()) {
                if (dep == null || !byId.containsKey(dep) || dep.equals(s.getId())) {
                    continue;
                }
                adj.computeIfAbsent(dep, k -> new ArrayList<>()).add(s.getId());
                indegree.merge(s.getId(), 1, Integer::sum);
            }
        }
        Deque<String> queue = new ArrayDeque<>();
        for (Map.Entry<String, Integer> e : indegree.entrySet()) {
            if (e.getValue() == 0) {
                queue.add(e.getKey());
            }
        }
        List<SubtaskConfig> ordered = new ArrayList<>(subtasks.size());
        Map<String, Boolean> emitted = new HashMap<>();
        while (!queue.isEmpty()) {
            String id = queue.poll();
            if (emitted.put(id, Boolean.TRUE) != null) {
                continue;
            }
            ordered.add(byId.get(id));
            for (String next : adj.getOrDefault(id, List.of())) {
                if (indegree.merge(next, -1, Integer::sum) == 0) {
                    queue.add(next);
                }
            }
        }
        // 成环未排出的按输入顺序补齐
        for (SubtaskConfig s : subtasks) {
            if (s != null && s.getId() != null && !emitted.containsKey(s.getId())) {
                ordered.add(s);
            }
        }
        return ordered;
    }

    /** 按 id 建索引（保持输入顺序；id 为 null 的忽略）。 */
    private static Map<String, SubtaskConfig> index(List<SubtaskConfig> subtasks) {
        Map<String, SubtaskConfig> byId = new LinkedHashMap<>();
        for (SubtaskConfig s : subtasks) {
            if (s != null && s.getId() != null) {
                byId.put(s.getId(), s);
            }
        }
        return byId;
    }
}
