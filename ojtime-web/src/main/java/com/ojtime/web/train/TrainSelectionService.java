package com.ojtime.web.train;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.ojtime.web.problem.entity.Problem;
import com.ojtime.web.problem.mapper.ProblemMapper;
import com.ojtime.web.problem.mapper.ProblemTagRefMapper;
import com.ojtime.web.problem.TagProblemJoin;
import com.ojtime.web.taglib.entity.Tag;
import com.ojtime.web.taglib.mapper.TagMapper;
import com.ojtime.web.train.dto.TrainDirectionDTO;
import com.ojtime.web.train.mapper.TrainQueryMapper;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 选题（规则模式）与候选池。（AI 模式见 {@link TrainAiSelectionService}）
 *
 * <p>规则模式：标签（含后代叶子）+ 难度区间 从本站题库确定性选题，排除给定 id 集合
 * （学生范围 = 该生已 AC 的题，可重复布置未 AC 的）。</p>
 */
@Service
public class TrainSelectionService {

    /** 单次预筛候选上限（送 AI 的题量上限；规则模式内部也用它）。 */
    public static final int CANDIDATE_LIMIT = 120;

    private final ProblemMapper problemMapper;
    private final TagMapper tagMapper;
    private final ProblemTagRefMapper tagRefMapper;
    private final TrainQueryMapper queryMapper;

    public TrainSelectionService(ProblemMapper problemMapper,
                                 TagMapper tagMapper,
                                 ProblemTagRefMapper tagRefMapper,
                                 TrainQueryMapper queryMapper) {
        this.problemMapper = problemMapper;
        this.tagMapper = tagMapper;
        this.tagRefMapper = tagRefMapper;
        this.queryMapper = queryMapper;
    }

    // ------------------------------------------------------------------
    // 学生历史
    // ------------------------------------------------------------------

    /** 某学生已 AC 的题目 id 集合。 */
    public Set<Long> acProblemIds(Long studentId) {
        if (studentId == null) {
            return Set.of();
        }
        return new LinkedHashSet<>(queryMapper.selectAcProblemIds(studentId));
    }

    /**
     * 某班级内「任一成员」已 AC 的题目 id 集合（一次性聚合，不逐人查）。
     *
     * <p>班级范围选题按此排除：班内有人 AC 过就不选。</p>
     */
    public Set<Long> acProblemIdsByClazz(Long clazzId) {
        if (clazzId == null) {
            return Set.of();
        }
        return new LinkedHashSet<>(queryMapper.selectAcProblemIdsByClazz(clazzId));
    }

    // ------------------------------------------------------------------
    // 候选池
    // ------------------------------------------------------------------

    /**
     * 按方向预筛候选（deleted=false，难度落在区间，命中任一选中标签/其后代叶子），
     * 排除 {@code exclude}，按 难度升、id 升 确定性排序，取前 {@code limit} 条。
     */
    public List<Problem> candidates(TrainDirectionDTO dir, Collection<Long> exclude, int limit) {
        int min = dir == null || dir.getDifficultyMin() == null ? 1 : dir.getDifficultyMin();
        int max = dir == null || dir.getDifficultyMax() == null ? 10 : dir.getDifficultyMax();
        if (min > max) {
            int t = min;
            min = max;
            max = t;
        }

        LambdaQueryWrapper<Problem> qw = new LambdaQueryWrapper<>();
        qw.eq(Problem::getDeleted, false);
        qw.ge(Problem::getDifficulty, min);
        qw.le(Problem::getDifficulty, max);

        List<Long> tagIds = dir == null ? List.of() : clean(dir.getTagIds());
        if (!tagIds.isEmpty()) {
            List<Long> ids = problemMapper.selectProblemIdsByAnyTag(tagMapper.expandToDescendants(tagIds));
            if (ids.isEmpty()) {
                return List.of();
            }
            qw.in(Problem::getId, ids);
        }
        Set<Long> ex = exclude == null ? Set.of() : new HashSet<>(exclude);
        if (!ex.isEmpty()) {
            qw.notIn(Problem::getId, ex);
        }
        qw.orderByAsc(Problem::getDifficulty).orderByAsc(Problem::getId);
        int cap = Math.min(Math.max(limit, 1), 500);
        qw.last("LIMIT " + cap);
        return problemMapper.selectList(qw);
    }

    /** 候选总量（用于「题量是否充足」判定，不截断）。 */
    public long candidateCount(TrainDirectionDTO dir, Collection<Long> exclude) {
        int min = dir == null || dir.getDifficultyMin() == null ? 1 : dir.getDifficultyMin();
        int max = dir == null || dir.getDifficultyMax() == null ? 10 : dir.getDifficultyMax();
        LambdaQueryWrapper<Problem> qw = new LambdaQueryWrapper<>();
        qw.eq(Problem::getDeleted, false);
        qw.ge(Problem::getDifficulty, min);
        qw.le(Problem::getDifficulty, max);
        List<Long> tagIds = dir == null ? List.of() : clean(dir.getTagIds());
        if (!tagIds.isEmpty()) {
            List<Long> ids = problemMapper.selectProblemIdsByAnyTag(tagMapper.expandToDescendants(tagIds));
            if (ids.isEmpty()) {
                return 0;
            }
            qw.in(Problem::getId, ids);
        }
        Set<Long> ex = exclude == null ? Set.of() : new HashSet<>(exclude);
        if (!ex.isEmpty()) {
            qw.notIn(Problem::getId, ex);
        }
        Long c = problemMapper.selectCount(qw);
        return c == null ? 0 : c;
    }

    // ------------------------------------------------------------------
    // 规则分布
    // ------------------------------------------------------------------

    /**
     * 把候选按每课次 {@code perLesson} 题、共 {@code lessonCount} 课次确定性切分。
     * 题不足时不硬凑：不足的课次题少/留空（由调用方标记「题量不足」）。
     */
    public List<LessonDraft> distributeByRule(List<Problem> pool, int lessonCount, int perLesson) {
        int n = Math.max(1, lessonCount);
        int per = Math.max(1, perLesson);
        List<LessonDraft> out = new ArrayList<>();
        int idx = 0;
        for (int i = 0; i < n; i++) {
            LessonDraft d = new LessonDraft();
            d.seq = i + 1;
            d.title = "第 " + (i + 1) + " 次课";
            d.target = null;
            List<Long> ids = new ArrayList<>();
            for (int j = 0; j < per && idx < pool.size(); j++, idx++) {
                ids.add(pool.get(idx).getId());
            }
            d.problemIds = ids;
            d.insufficient = ids.size() < per;
            out.add(d);
        }
        return out;
    }

    // ------------------------------------------------------------------
    // 题目标签（P3：考试组卷按薄弱知识点覆盖）
    // ------------------------------------------------------------------

    /** 批量：题目 id → 标签 id 列表。 */
    public Map<Long, List<Long>> tagIdsOfProblems(Collection<Long> problemIds) {
        Map<Long, List<Long>> map = new HashMap<>();
        if (problemIds == null || problemIds.isEmpty()) {
            return map;
        }
        for (TagProblemJoin j : tagRefMapper.selectTagsByProblemIds(new ArrayList<>(problemIds))) {
            map.computeIfAbsent(j.getProblemId(), k -> new ArrayList<>()).add(j.getId());
        }
        return map;
    }

    /** 单题标签 id 列表。 */
    public List<Long> tagIdsOfProblem(Long problemId) {
        if (problemId == null) {
            return List.of();
        }
        return tagRefMapper.selectTagIds(problemId);
    }

    /** 批量：题目标签联查原始行（含 id + name）。 */
    public List<TagProblemJoin> tagJoinsOf(Collection<Long> problemIds) {
        if (problemIds == null || problemIds.isEmpty()) {
            return List.of();
        }
        return tagRefMapper.selectTagsByProblemIds(new ArrayList<>(problemIds));
    }

    /** 标签 id → 名称。 */
    public Map<Long, String> tagNameMap(List<Long> tagIds) {
        Map<Long, String> map = new LinkedHashMap<>();
        List<Long> ids = clean(tagIds);
        if (ids.isEmpty()) {
            return map;
        }
        for (Tag t : tagMapper.selectBatchIds(ids)) {
            map.put(t.getId(), t.getName());
        }
        return map;
    }

    /** 按标签名称精确查 id。 */
    public List<Long> tagIdsByName(List<String> names) {
        List<String> ns = new ArrayList<>();
        if (names != null) {
            for (String n : names) {
                if (n != null && !n.isBlank()) {
                    ns.add(n.trim());
                }
            }
        }
        if (ns.isEmpty()) {
            return List.of();
        }
        LambdaQueryWrapper<Tag> qw = new LambdaQueryWrapper<>();
        qw.in(Tag::getName, ns);
        List<Long> out = new ArrayList<>();
        for (Tag t : tagMapper.selectList(qw)) {
            out.add(t.getId());
        }
        return out;
    }

    // ------------------------------------------------------------------
    // 辅助
    // ------------------------------------------------------------------

    /** 题目标签名（批量）。 */
    public Map<Long, List<String>> tagNamesOf(Collection<Long> problemIds) {
        Map<Long, List<String>> map = new HashMap<>();
        if (problemIds == null || problemIds.isEmpty()) {
            return map;
        }
        for (TagProblemJoin j : tagRefMapper.selectTagsByProblemIds(new ArrayList<>(problemIds))) {
            map.computeIfAbsent(j.getProblemId(), k -> new ArrayList<>()).add(j.getName());
        }
        return map;
    }

    /** 标签 id → 名称（用于提示/提示词）。 */
    public List<String> tagNames(List<Long> tagIds) {
        List<String> out = new ArrayList<>();
        List<Long> ids = clean(tagIds);
        if (ids.isEmpty()) {
            return out;
        }
        Map<Long, String> byId = new LinkedHashMap<>();
        for (Tag t : tagMapper.selectBatchIds(ids)) {
            byId.put(t.getId(), t.getName());
        }
        for (Long id : ids) {
            String nm = byId.get(id);
            if (nm != null) {
                out.add(nm);
            }
        }
        return out;
    }

    public Problem getProblem(Long id) {
        if (id == null) {
            return null;
        }
        Problem p = problemMapper.selectById(id);
        if (p == null || Boolean.TRUE.equals(p.getDeleted())) {
            return null;
        }
        return p;
    }

    private static List<Long> clean(List<Long> raw) {
        if (raw == null) {
            return List.of();
        }
        List<Long> out = new ArrayList<>();
        for (Long v : raw) {
            if (v != null && !out.contains(v)) {
                out.add(v);
            }
        }
        return out;
    }

    /** 一次课次的选题草稿。 */
    public static class LessonDraft {
        public int seq;
        public String title;
        public String target;
        public List<Long> problemIds = new ArrayList<>();
        public boolean insufficient;
    }
}
