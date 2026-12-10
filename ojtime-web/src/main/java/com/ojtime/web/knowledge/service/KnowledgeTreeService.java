package com.ojtime.web.knowledge.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.ojtime.web.audit.Audit;
import com.ojtime.web.audit.AuditContext;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.common.ResourceNotFoundException;
import com.ojtime.web.knowledge.dto.KnowledgeImpactVO;
import com.ojtime.web.knowledge.dto.KnowledgeTagUpsertRequest;
import com.ojtime.web.knowledge.dto.KnowledgeTagVO;
import com.ojtime.web.knowledge.dto.PrerequisiteRequest;
import com.ojtime.web.knowledge.dto.TagCountRow;
import com.ojtime.web.knowledge.entity.KnowledgePrerequisite;
import com.ojtime.web.knowledge.entity.KnowledgeTag;
import com.ojtime.web.knowledge.mapper.DataQualityMapper;
import com.ojtime.web.knowledge.mapper.KnowledgePrerequisiteMapper;
import com.ojtime.web.knowledge.mapper.KnowledgeTagMapper;
import com.ojtime.web.knowledge.mapper.ProblemKnowledgeRefMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 知识点树服务（训练模块）。
 *
 * <p>「整体替换」后：知识点树 = 规范标签库 {@code tag} 表的 {@code dimension='knowledge'} 行
 * （239 条）。旧 {@code knowledge_tag} 表已备份且不再引用。读：树查询 / 覆盖率快照——登录可读；
 * 写：节点增删改 + 前置关系——需管理员权限点 {@link PermKeys#PROBLEM_TAG_MANAGE}。</p>
 *
 * <p>所有查询强制 {@code dimension='knowledge'}，避免读到 source/type/year 维度。</p>
 */
@Service
public class KnowledgeTreeService {

    /** 本表维度（规范标签库 knowledge 维度）。 */
    private static final String DIM = "knowledge";

    private final KnowledgeTagMapper tagMapper;
    private final KnowledgePrerequisiteMapper prereqMapper;
    private final ProblemKnowledgeRefMapper problemKRefMapper;
    private final DataQualityMapper dataQualityMapper;

    public KnowledgeTreeService(KnowledgeTagMapper tagMapper,
                                KnowledgePrerequisiteMapper prereqMapper,
                                ProblemKnowledgeRefMapper problemKRefMapper,
                                DataQualityMapper dataQualityMapper) {
        this.tagMapper = tagMapper;
        this.prereqMapper = prereqMapper;
        this.problemKRefMapper = problemKRefMapper;
        this.dataQualityMapper = dataQualityMapper;
    }

    // ==================================================================
    // 查询
    // ==================================================================

    /** 知识点树（根节点列表，children 递归）。 */
    public List<KnowledgeTagVO> tree(boolean withCount) {
        List<KnowledgeTag> all = tagMapper.selectList(new LambdaQueryWrapper<KnowledgeTag>()
                .eq(KnowledgeTag::getDeleted, false)
                .eq(KnowledgeTag::getDimension, DIM));
        Map<Long, Long> counts = new HashMap<>();
        if (withCount) {
            for (TagCountRow r : problemKRefMapper.countActiveProblemsByTag()) {
                counts.put(r.getKnowledgeTagId(), r.getCnt() == null ? 0L : r.getCnt());
            }
        }
        Map<Long, List<KnowledgeTag>> byParent = new LinkedHashMap<>();
        for (KnowledgeTag t : all) {
            byParent.computeIfAbsent(t.getParentId(), k -> new ArrayList<>()).add(t);
        }
        byParent.values().forEach(list -> list.sort((a, b) -> {
            int s = Integer.compare(nz(a.getSort()), nz(b.getSort()));
            if (s != 0) {
                return s;
            }
            int n = compareName(a.getName(), b.getName());
            return n != 0 ? n : Long.compare(nz(a.getId()), nz(b.getId()));
        }));
        return buildChildren(byParent, null, counts);
    }

    /** 全部前置关系（扁平）。 */
    public List<KnowledgePrerequisite> listPrerequisites() {
        return prereqMapper.listAll();
    }

    /** 迁移影响 / 覆盖率快照。 */
    public KnowledgeImpactVO impact() {
        KnowledgeImpactVO vo = new KnowledgeImpactVO();
        long total = tagMapper.selectCount(new LambdaQueryWrapper<KnowledgeTag>()
                .eq(KnowledgeTag::getDeleted, false).eq(KnowledgeTag::getDimension, DIM));
        long roots = tagMapper.selectCount(new LambdaQueryWrapper<KnowledgeTag>()
                .eq(KnowledgeTag::getDeleted, false).eq(KnowledgeTag::getDimension, DIM)
                .isNull(KnowledgeTag::getParentId));
        long manual = tagMapper.selectCount(new LambdaQueryWrapper<KnowledgeTag>()
                .eq(KnowledgeTag::getDeleted, false).eq(KnowledgeTag::getDimension, DIM)
                .eq(KnowledgeTag::getSource, "manual"));
        vo.setKnowledgeTagTotal(total);
        vo.setKnowledgeRoots(roots);
        vo.setKnowledgeChildren(total - roots);
        vo.setKnowledgeManual(manual);
        vo.setRefTotal(dataQualityMapper.countRefs());
        vo.setActiveProblems(dataQualityMapper.countActiveProblems());
        vo.setCoveredProblems(dataQualityMapper.countActiveWithKnowledge());
        vo.setOrphanProblems(vo.getActiveProblems() - vo.getCoveredProblems());
        vo.setCoverage(rate(vo.getCoveredProblems(), vo.getActiveProblems()));
        vo.setTagTotal(tagCount());
        return vo;
    }

    // ==================================================================
    // 写（管理员 · problem.tag.manage）
    // ==================================================================

    /** 新建知识点节点。 */
    @Audit(action = "knowledge.create", targetType = "knowledge_tag")
    @Transactional
    public KnowledgeTag create(KnowledgeTagUpsertRequest req) {
        PermissionService.require(PermKeys.PROBLEM_TAG_MANAGE, "仅管理员可维护知识点树");
        if (req == null) {
            throw new IllegalArgumentException("请求体不能为空");
        }
        String name = trim(req.getName());
        if (name.isEmpty()) {
            throw new IllegalArgumentException("知识点名不能为空");
        }
        if (name.length() > 64) {
            throw new IllegalArgumentException("知识点名不能超过 64 字符");
        }
        Long parentId = req.getParentId();
        KnowledgeTag parent = null;
        if (parentId != null) {
            parent = requireExist(parentId);
        }
        requireSameLevelNameFree(parentId, name, null);
        KnowledgeTag t = new KnowledgeTag();
        t.setId(tagMapper.nextId());
        t.setName(name);
        t.setDimension(DIM);
        t.setCode(trimToNull(req.getCode()));
        t.setColor(trimToNull(req.getColor()));
        t.setParentId(parentId);
        t.setIsLeaf(true);
        t.setLevel(levelOf(parent));
        t.setPath(pathOf(parent, name));
        t.setSort(req.getSort() == null ? 0 : req.getSort());
        t.setSource("manual");
        t.setDeleted(false);
        tagMapper.insert(t);
        return t;
    }

    /** 更新知识点节点（名称 / code / 颜色 / 父节点 / 排序）。 */
    @Audit(action = "knowledge.update", targetType = "knowledge_tag", idArg = 0)
    @Transactional
    public KnowledgeTag update(Long id, KnowledgeTagUpsertRequest req) {
        PermissionService.require(PermKeys.PROBLEM_TAG_MANAGE, "仅管理员可维护知识点树");
        KnowledgeTag t = requireExist(id);
        AuditContext.before(t);
        boolean rename = false;
        if (req.getName() != null) {
            String name = trim(req.getName());
            if (name.isEmpty()) {
                throw new IllegalArgumentException("知识点名不能为空");
            }
            if (name.length() > 64) {
                throw new IllegalArgumentException("知识点名不能超过 64 字符");
            }
            requireSameLevelNameFree(t.getParentId(), name, id);
            t.setName(name);
            rename = true;
        }
        if (req.getCode() != null) {
            t.setCode(trimToNull(req.getCode()));
        }
        if (req.getColor() != null) {
            t.setColor(trimToNull(req.getColor()));
        }
        if (req.getParentId() != null) {
            Long pid = req.getParentId();
            if (pid.equals(id)) {
                throw new IllegalArgumentException("父节点不能是自己");
            }
            KnowledgeTag parent = requireExist(pid);
            requireNoCycle(id, pid);
            requireSameLevelNameFree(pid, t.getName(), id);
            t.setParentId(pid);
            t.setLevel(levelOf(parent));
            t.setPath(pathOf(parent, t.getName()));
        } else if (rename) {
            KnowledgeTag parent = t.getParentId() == null ? null : tagMapper.selectById(t.getParentId());
            t.setPath(pathOf(parent, t.getName()));
        }
        if (req.getSort() != null) {
            t.setSort(req.getSort());
        }
        tagMapper.updateById(t);
        return t;
    }

    /** 删除知识点节点（软删：置 deleted=true；有未删除子节点时拒绝）。 */
    @Audit(action = "knowledge.delete", targetType = "knowledge_tag", idArg = 0)
    @Transactional
    public void delete(Long id) {
        PermissionService.require(PermKeys.PROBLEM_TAG_MANAGE, "仅管理员可维护知识点树");
        KnowledgeTag t = requireExist(id);
        Long childCount = tagMapper.selectCount(new LambdaQueryWrapper<KnowledgeTag>()
                .eq(KnowledgeTag::getDeleted, false).eq(KnowledgeTag::getDimension, DIM)
                .eq(KnowledgeTag::getParentId, id));
        if (childCount != null && childCount > 0) {
            throw new IllegalArgumentException("该知识点下仍有子节点，请先删除子节点");
        }
        AuditContext.before(t);
        problemKRefMapper.deleteByTag(id);
        prereqMapper.deleteByTag(id);
        t.setDeleted(true);
        tagMapper.updateById(t);
    }

    /** 新增前置关系。 */
    @Audit(action = "knowledge.prerequisite.add", targetType = "knowledge_tag")
    @Transactional
    public void addPrerequisite(PrerequisiteRequest req) {
        PermissionService.require(PermKeys.PROBLEM_TAG_MANAGE, "仅管理员可维护知识点树");
        if (req == null || req.getTagId() == null || req.getPrerequisiteTagId() == null) {
            throw new IllegalArgumentException("tagId 与 prerequisiteTagId 不能为空");
        }
        if (req.getTagId().equals(req.getPrerequisiteTagId())) {
            throw new IllegalArgumentException("知识点不能依赖自己");
        }
        requireExist(req.getTagId());
        requireExist(req.getPrerequisiteTagId());
        prereqMapper.insertPrereq(req.getTagId(), req.getPrerequisiteTagId());
    }

    /** 删除前置关系。 */
    @Audit(action = "knowledge.prerequisite.remove", targetType = "knowledge_tag")
    @Transactional
    public void removePrerequisite(Long tagId, Long prerequisiteTagId) {
        PermissionService.require(PermKeys.PROBLEM_TAG_MANAGE, "仅管理员可维护知识点树");
        prereqMapper.deletePrereq(tagId, prerequisiteTagId);
    }

    // ==================================================================
    // 内部
    // ==================================================================

    private static Short levelOf(KnowledgeTag parent) {
        if (parent == null) {
            return 1;
        }
        short pl = parent.getLevel() == null ? 0 : parent.getLevel();
        return (short) (pl + 1);
    }

    private static String pathOf(KnowledgeTag parent, String name) {
        String base = parent == null || parent.getPath() == null ? "" : parent.getPath();
        return base.isEmpty() ? name : base + "/" + name;
    }

    private List<KnowledgeTagVO> buildChildren(Map<Long, List<KnowledgeTag>> byParent, Long parentId,
                                              Map<Long, Long> counts) {
        List<KnowledgeTagVO> out = new ArrayList<>();
        for (KnowledgeTag t : byParent.getOrDefault(parentId, List.of())) {
            KnowledgeTagVO vo = toVO(t, counts);
            vo.setChildren(buildChildren(byParent, t.getId(), counts));
            out.add(vo);
        }
        return out;
    }

    private KnowledgeTagVO toVO(KnowledgeTag t, Map<Long, Long> counts) {
        KnowledgeTagVO vo = new KnowledgeTagVO();
        vo.setId(t.getId());
        vo.setName(t.getName());
        vo.setCode(t.getCode());
        vo.setColor(t.getColor());
        vo.setParentId(t.getParentId());
        vo.setSort(t.getSort());
        vo.setSource(t.getSource());
        vo.setSourceTagId(t.getSourceTagId());
        vo.setProblemCount(counts.getOrDefault(t.getId(), 0L));
        return vo;
    }

    private KnowledgeTag requireExist(Long id) {
        KnowledgeTag t = tagMapper.selectById(id);
        if (t == null || Boolean.TRUE.equals(t.getDeleted()) || !DIM.equals(t.getDimension())) {
            throw new ResourceNotFoundException("知识点不存在: id=" + id);
        }
        return t;
    }

    private void requireSameLevelNameFree(Long parentId, String name, Long excludeId) {
        LambdaQueryWrapper<KnowledgeTag> qw = new LambdaQueryWrapper<KnowledgeTag>()
                .eq(KnowledgeTag::getDeleted, false)
                .eq(KnowledgeTag::getDimension, DIM)
                .eq(KnowledgeTag::getName, name);
        if (parentId == null) {
            qw.isNull(KnowledgeTag::getParentId);
        } else {
            qw.eq(KnowledgeTag::getParentId, parentId);
        }
        if (excludeId != null) {
            qw.ne(KnowledgeTag::getId, excludeId);
        }
        Long cnt = tagMapper.selectCount(qw);
        if (cnt != null && cnt > 0) {
            throw new IllegalArgumentException("同级下已存在同名知识点: " + name);
        }
    }

    /** 防止把节点挂到自己的后代下（成环）。 */
    private void requireNoCycle(Long id, Long newParentId) {
        Long cur = newParentId;
        int guard = 0;
        while (cur != null && guard++ < 100) {
            if (cur.equals(id)) {
                throw new IllegalArgumentException("不能把知识点挂到自己的后代下（会形成环）");
            }
            KnowledgeTag p = tagMapper.selectById(cur);
            if (p == null) {
                break;
            }
            cur = p.getParentId();
        }
    }

    private long tagCount() {
        // 规范标签库总标签数（全维度）
        Long c = tagMapper.selectCount(new LambdaQueryWrapper<KnowledgeTag>()
                .eq(KnowledgeTag::getDeleted, false));
        return c == null ? 0L : c;
    }

    private static double rate(long num, long den) {
        return den <= 0 ? 0d : Math.round(10000.0 * num / den) / 10000.0;
    }

    private static int compareName(String a, String b) {
        return a == null ? (b == null ? 0 : -1) : (b == null ? 1 : a.compareTo(b));
    }

    private static int nz(Integer v) {
        return v == null ? 0 : v;
    }

    private static long nz(Long v) {
        return v == null ? 0L : v;
    }

    private static String trim(String s) {
        return s == null ? "" : s.trim();
    }

    private static String trimToNull(String s) {
        if (s == null) {
            return null;
        }
        String t = s.trim();
        return t.isEmpty() ? null : t;
    }
}
