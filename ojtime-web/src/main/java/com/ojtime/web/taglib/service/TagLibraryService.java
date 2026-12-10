package com.ojtime.web.taglib.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.ojtime.web.taglib.dto.TagCountRow;
import com.ojtime.web.taglib.dto.TagOptionVO;
import com.ojtime.web.taglib.dto.TagSearchHit;
import com.ojtime.web.taglib.dto.TagVO;
import com.ojtime.web.taglib.entity.Tag;
import com.ojtime.web.problem.mapper.ProblemTagRefMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 规范标签库服务（表 tag / tag_alias / problem_tag）。
 *
 * <p>只读查询 + 题目挂载/摘除。规则：题目只挂叶子标签；搜索先 name 再 alias，统一落到规范 id。</p>
 */
@Service
public class TagLibraryService {

    private final com.ojtime.web.taglib.mapper.TagMapper tagMapper;
    private final ProblemTagRefMapper problemTagMapper;

    public TagLibraryService(com.ojtime.web.taglib.mapper.TagMapper tagMapper,
                             ProblemTagRefMapper problemTagMapper) {
        this.tagMapper = tagMapper;
        this.problemTagMapper = problemTagMapper;
    }

    /** 某维度标签树（含在用题数）。dimension 为空时返回全部（以 null 为根，扁平列出）。 */
    public List<TagVO> tree(String dimension, boolean withCount) {
        LambdaQueryWrapper<Tag> w = new LambdaQueryWrapper<Tag>().eq(Tag::getDeleted, false);
        if (dimension != null && !dimension.isBlank()) {
            w.eq(Tag::getDimension, dimension);
        }
        List<Tag> all = tagMapper.selectList(w);
        Map<Long, Long> counts = new HashMap<>();
        if (withCount) {
            for (TagCountRow r : tagMapper.countActiveProblemsByTag()) {
                counts.put(r.getTagId(), r.getCnt() == null ? 0L : r.getCnt());
            }
        }
        Map<Long, List<Tag>> byParent = new LinkedHashMap<>();
        for (Tag t : all) {
            byParent.computeIfAbsent(t.getParentId(), k -> new ArrayList<>()).add(t);
        }
        byParent.values().forEach(l -> l.sort(Comparator
                .comparingInt((Tag t) -> t.getSortOrder() == null ? 0 : t.getSortOrder())
                .thenComparing(t -> t.getName() == null ? "" : t.getName())));
        return build(byParent, null, counts);
    }

    /** 全量标签下拉项（供 /api/tags；按维度 + 排序输出）。 */
    public List<TagOptionVO> options() {
        List<Tag> all = tagMapper.selectList(new LambdaQueryWrapper<Tag>()
                .eq(Tag::getDeleted, false)
                .orderByAsc(Tag::getDimension)
                .orderByAsc(Tag::getSortOrder)
                .orderByAsc(Tag::getId));
        List<TagOptionVO> out = new ArrayList<>(all.size());
        for (Tag t : all) {
            TagOptionVO vo = new TagOptionVO();
            vo.setId(t.getId());
            vo.setName(t.getName());
            vo.setDimension(t.getDimension());
            vo.setCategory(t.getDimension());
            vo.setColor(t.getColor());
            vo.setParentId(t.getParentId());
            vo.setLevel(t.getLevel() == null ? null : t.getLevel().intValue());
            vo.setIsLeaf(t.getIsLeaf());
            vo.setPath(t.getPath());
            out.add(vo);
        }
        return out;
    }

    /** 按 name / 别名搜索（返回命中的规范标签，去重，规范名精确/前缀优先）。 */
    public List<TagSearchHit> search(String q) {
        if (q == null || q.isBlank()) {
            return List.of();
        }
        String key = q.trim().toLowerCase();
        List<TagSearchHit> raw = tagMapper.search(key);
        Map<Long, TagSearchHit> best = new LinkedHashMap<>();
        for (TagSearchHit h : raw) {
            TagSearchHit cur = best.get(h.getId());
            if (cur == null || rank(h, key) < rank(cur, key)) {
                best.put(h.getId(), h);
            }
        }
        List<TagSearchHit> out = new ArrayList<>(best.values());
        out.sort(Comparator.comparingInt(h -> rank(h, key)));
        return out;
    }

    private int rank(TagSearchHit h, String key) {
        String n = h.getName() == null ? "" : h.getName().toLowerCase();
        String a = h.getMatchedText() == null ? "" : h.getMatchedText().toLowerCase();
        if (n.equals(key) || a.equals(key)) {
            return 0;
        }
        if (n.startsWith(key) || a.startsWith(key)) {
            return 1;
        }
        return 2;
    }

    /** 某题已挂的标签。 */
    public List<Tag> tagsOfProblem(Long problemId) {
        List<Long> ids = problemTagMapper.selectTagIds(problemId);
        if (ids.isEmpty()) {
            return List.of();
        }
        return tagMapper.selectBatchIds(ids);
    }

    /** 给题目挂标签（仅叶子；幂等）。 */
    @Transactional
    public int attach(Long problemId, List<Long> tagIds) {
        if (tagIds == null) {
            return 0;
        }
        int n = 0;
        for (Long id : tagIds) {
            if (id == null) {
                continue;
            }
            Tag t = tagMapper.selectById(id);
            if (t == null || Boolean.TRUE.equals(t.getDeleted())) {
                throw new IllegalArgumentException("标签不存在：" + id);
            }
            if (Boolean.FALSE.equals(t.getIsLeaf())) {
                throw new IllegalArgumentException("只能挂叶子标签；「" + t.getName() + "」是非叶子，请选其子节点");
            }
            n += problemTagMapper.insertRef(problemId, id);
        }
        return n;
    }

    /** 摘除题目上的某标签。 */
    @Transactional
    public int detach(Long problemId, Long tagId) {
        return problemTagMapper.deleteRef(problemId, tagId);
    }

    // ------------------------------------------------------------------

    private List<TagVO> build(Map<Long, List<Tag>> byParent, Long parentId, Map<Long, Long> counts) {
        List<TagVO> out = new ArrayList<>();
        for (Tag t : byParent.getOrDefault(parentId, List.of())) {
            TagVO vo = new TagVO();
            vo.setId(t.getId());
            vo.setName(t.getName());
            vo.setDimension(t.getDimension());
            vo.setParentId(t.getParentId());
            vo.setLevel(t.getLevel() == null ? null : t.getLevel().intValue());
            vo.setIsLeaf(t.getIsLeaf());
            vo.setSortOrder(t.getSortOrder());
            vo.setPath(t.getPath());
            vo.setProblemCount(counts.getOrDefault(t.getId(), 0L));
            vo.setChildren(build(byParent, t.getId(), counts));
            out.add(vo);
        }
        return out;
    }
}
