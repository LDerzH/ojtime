package com.ojtime.web.taglib.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.ojtime.web.audit.Audit;
import com.ojtime.web.audit.AuditContext;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.common.ResourceNotFoundException;
import com.ojtime.web.problem.TagCategories;
import com.ojtime.web.taglib.dto.AliasRequest;
import com.ojtime.web.taglib.dto.TagAdminVO;
import com.ojtime.web.taglib.dto.TagCountRow;
import com.ojtime.web.taglib.dto.TagImportResult;
import com.ojtime.web.taglib.dto.TagSearchHit;
import com.ojtime.web.taglib.dto.TagUpsertRequest;
import com.ojtime.web.taglib.dto.TaggedProblemVO;
import com.ojtime.web.taglib.entity.Tag;
import com.ojtime.web.taglib.entity.TagAlias;
import com.ojtime.web.taglib.mapper.TagAdminMapper;
import com.ojtime.web.taglib.mapper.TagMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 标签库「管理」服务（后台页 {@code /admin/tags} 的后端）。
 *
 * <p>在只读 {@link TagLibraryService} 之上补齐<b>写能力</b>：增/改/删标签、别名增删、
 * 题目挂/摘标签、导入/导出，并强制标签库权威规则：</p>
 * <ul>
 *   <li>同维度 {@code name} 唯一；</li>
 *   <li>别名全局唯一（不区分大小写）且不与任何 {@code name} 重复；</li>
 *   <li>题目只挂叶子标签；</li>
 *   <li>删除仅限「叶子 + 无任何引用（题目/训练数据）」。</li>
 * </ul>
 *
 * <p>权限：读 {@code problem.tag}（教师起）；写 {@code problem.tag.manage}（管理员）。</p>
 */
@Service
public class TagAdminService {

    private static final int MAX_NAME = 64;

    private final TagMapper tagMapper;
    private final TagAdminMapper adminMapper;
    private final TagLibraryService tagLibraryService;

    public TagAdminService(TagMapper tagMapper, TagAdminMapper adminMapper, TagLibraryService tagLibraryService) {
        this.tagMapper = tagMapper;
        this.adminMapper = adminMapper;
        this.tagLibraryService = tagLibraryService;
    }

    // ==================================================================
    // 读
    // ==================================================================

    /** 扁平列表：按维度 / 父节点 / 关键字筛选（关键字命中 name / 别名 / 路径）。 */
    public List<TagAdminVO> list(String dimension, Long parentId, String keyword) {
        requireRead();
        List<Tag> all = loadTags(dimension);
        List<Long> ids = all.stream().map(Tag::getId).toList();
        Map<Long, List<String>> aliases = aliasesFor(ids);
        Map<Long, Long> counts = counts();

        String kw = keyword == null ? "" : keyword.trim().toLowerCase();
        List<TagAdminVO> out = new ArrayList<>();
        for (Tag t : all) {
            if (parentId != null) {
                if (!parentId.equals(t.getParentId())) {
                    continue;
                }
            }
            if (!kw.isEmpty() && !matchKeyword(t, kw, aliases.getOrDefault(t.getId(), List.of()))) {
                continue;
            }
            out.add(toVO(t, aliases.getOrDefault(t.getId(), List.of()), counts.getOrDefault(t.getId(), 0L)));
        }
        return out;
    }

    /** 维度标签树（以 {@code parentId == null} 为根递归）。 */
    public List<TagAdminVO> tree(String dimension) {
        requireRead();
        List<Tag> all = loadTags(dimension);
        List<Long> ids = all.stream().map(Tag::getId).toList();
        Map<Long, List<String>> aliases = aliasesFor(ids);
        Map<Long, Long> counts = counts();

        Map<Long, List<Tag>> byParent = new LinkedHashMap<>();
        for (Tag t : all) {
            byParent.computeIfAbsent(t.getParentId(), k -> new ArrayList<>()).add(t);
        }
        byParent.values().forEach(l -> l.sort(siblingOrder()));
        return build(byParent, null, aliases, counts);
    }

    /** 按规范名 / 别名搜索（复用只读实现，返回命中规范标签 + 路径）。 */
    public List<TagSearchHit> search(String q) {
        requireRead();
        return tagLibraryService.search(q);
    }

    /** 某标签下挂的题目。 */
    public List<TaggedProblemVO> problemsOfTag(Long tagId, boolean includeDeleted) {
        requireRead();
        requireTag(tagId);
        return adminMapper.problemsOfTag(tagId, includeDeleted);
    }

    // ==================================================================
    // 写：标签增删改（管理员）
    // ==================================================================

    /** 新建标签（默认叶子；父节点自动变非叶子）。 */
    @Audit(action = "tag.create", targetType = "tag")
    @Transactional
    public TagAdminVO create(TagUpsertRequest req) {
        requireManage();
        if (req == null) {
            throw new IllegalArgumentException("请求体不能为空");
        }
        String dimension = validateDimension(req.getDimension());
        String name = validateName(req.getName());
        if (adminMapper.findTagIdByName(dimension, name, null) != null) {
            throw new IllegalArgumentException("该维度下已存在同名标签「" + name + "」");
        }
        Tag parent = null;
        if (req.getParentId() != null) {
            parent = requireTag(req.getParentId());
            if (!dimension.equals(parent.getDimension())) {
                throw new IllegalArgumentException("父节点与新增标签必须属于同一维度");
            }
        }
        Integer level = resolveLevel(dimension, parent, req.getLevel(), null);

        Tag t = new Tag();
        t.setId(adminMapper.nextId());
        t.setName(name);
        t.setDimension(dimension);
        t.setParentId(parent == null ? null : parent.getId());
        t.setLevel(shortOf(level));
        t.setIsLeaf(true);
        t.setSortOrder(req.getSortOrder() == null
                ? adminMapper.maxSortOrder(dimension, parent == null ? null : parent.getId()) + 1
                : req.getSortOrder());
        t.setPath(pathOf(parent, name));
        t.setSource("manual");
        t.setDeleted(false);
        tagMapper.insert(t);

        // 父节点吸收新子节点 → 变非叶子
        if (parent != null && Boolean.TRUE.equals(parent.getIsLeaf())) {
            adminMapper.updateShape(parent.getId(), false, intOf(parent.getLevel()), parent.getPath());
        }
        // 别名
        if (req.getAliases() != null) {
            for (String a : new LinkedHashSet<>(req.getAliases())) {
                addAliasInternal(t.getId(), a);
            }
        }
        AuditContext.targetId(t.getId());
        return toVO(t, aliasesFor(List.of(t.getId())).getOrDefault(t.getId(), List.of()), 0L);
    }

    /** 编辑标签（改名 / 排序 / 层级 / 移父 / 整体替换别名）。 */
    @Audit(action = "tag.update", targetType = "tag", idArg = 0)
    @Transactional
    public TagAdminVO update(Long id, TagUpsertRequest req) {
        requireManage();
        if (req == null) {
            throw new IllegalArgumentException("请求体不能为空");
        }
        Tag t = requireTag(id);
        AuditContext.before(t);
        if (req.getDimension() != null && !req.getDimension().equals(t.getDimension())) {
            throw new IllegalArgumentException("标签维度不可修改（如需变更请删除后重建）");
        }
        String oldPath = t.getPath();
        String oldName = t.getName();
        boolean renamed = false;
        if (req.getName() != null) {
            String name = validateName(req.getName());
            if (!name.equals(t.getName())) {
                if (adminMapper.findTagIdByName(t.getDimension(), name, id) != null) {
                    throw new IllegalArgumentException("该维度下已存在同名标签「" + name + "」");
                }
                t.setName(name);
                renamed = true;
            }
        }
        Long oldParentId = t.getParentId();
        boolean moved = false;
        if (req.getParentId() != null && !req.getParentId().equals(t.getParentId())) {
            Long pid = req.getParentId();
            Tag parent = requireTag(pid);
            if (!parent.getDimension().equals(t.getDimension())) {
                throw new IllegalArgumentException("父节点与标签必须属于同一维度");
            }
            if (adminMapper.descendantIds(id).contains(pid)) {
                throw new IllegalArgumentException("父节点不能是本标签的后代（会形成环）");
            }
            t.setParentId(pid);
            moved = true;
        }
        if (req.getSortOrder() != null) {
            t.setSortOrder(req.getSortOrder());
        }
        Tag newParent = t.getParentId() == null ? null : tagMapper.selectById(t.getParentId());
        if (renamed || moved) {
            t.setPath(pathOf(newParent, t.getName()));
            if (t.getPath() != null && !t.getPath().equals(oldPath)) {
                adminMapper.updatePathPrefix(oldPath == null ? oldName : oldPath, t.getPath());
            }
        }
        if ("knowledge".equals(t.getDimension())) {
            Integer level = resolveLevel(t.getDimension(), newParent, req.getLevel(), intOf(t.getLevel()));
            t.setLevel(shortOf(level));
        }
        tagMapper.updateById(t);

        // 移父后同步新旧父节点的叶子标记
        if (moved) {
            if (oldParentId != null) {
                maybeMarkLeaf(oldParentId);
            }
            if (newParent != null && Boolean.TRUE.equals(newParent.getIsLeaf())) {
                adminMapper.updateShape(newParent.getId(), false, intOf(newParent.getLevel()), newParent.getPath());
            }
            if ("knowledge".equals(t.getDimension()) && t.getLevel() != null) {
                adminMapper.updateSubtreeLevel(t.getId(), intOf(t.getLevel()));
            }
        }
        // 别名整体替换
        if (req.getAliases() != null) {
            adminMapper.deleteAliasesByTag(id);
            for (String a : new LinkedHashSet<>(req.getAliases())) {
                addAliasInternal(id, a);
            }
        }
        return toVO(t, aliasesFor(List.of(id)).getOrDefault(id, List.of()),
                counts().getOrDefault(id, 0L));
    }

    /** 删除标签（仅限：叶子 + 无题目引用 + 无训练数据引用）。 */
    @Audit(action = "tag.delete", targetType = "tag", idArg = 0)
    @Transactional
    public void delete(Long id) {
        requireManage();
        Tag t = requireTag(id);
        AuditContext.before(t);
        long children = adminMapper.countChildren(id);
        if (children > 0) {
            throw new IllegalArgumentException("「" + t.getName() + "」含有 " + children
                    + " 个子标签，非叶子不能删除；请先删除或移动其子标签");
        }
        long refs = adminMapper.countProblemRefs(id);
        if (refs > 0) {
            throw new IllegalArgumentException("「" + t.getName() + "」已被 " + refs
                    + " 道题挂载，不能删除；请先在题目上摘除该标签");
        }
        long training = adminMapper.countTrainingRefs(id);
        if (training > 0) {
            throw new IllegalArgumentException("「" + t.getName() + "」被训练数据引用（掌握度/补救包/前置关系 "
                    + training + " 处），不能删除");
        }
        adminMapper.deleteAliasesByTag(id);
        tagMapper.deleteById(id);
        if (t.getParentId() != null) {
            maybeMarkLeaf(t.getParentId());
        }
    }

    // ==================================================================
    // 写：别名（管理员）
    // ==================================================================

    /** 新增别名（全局唯一、不区分大小写、不与任何标签名重复）。 */
    @Audit(action = "tag.alias.add", targetType = "tag", idArg = 0)
    @Transactional
    public TagAdminVO addAlias(Long id, AliasRequest req) {
        requireManage();
        Tag t = requireTag(id);
        String alias = req == null ? null : req.resolve();
        addAliasInternal(id, alias);
        return toVO(t, aliasesFor(List.of(id)).getOrDefault(id, List.of()),
                counts().getOrDefault(id, 0L));
    }

    /** 删除别名。 */
    @Audit(action = "tag.alias.remove", targetType = "tag", idArg = 0)
    @Transactional
    public int removeAlias(Long id, String alias) {
        requireManage();
        requireTag(id);
        if (alias == null || alias.isBlank()) {
            throw new IllegalArgumentException("别名不能为空");
        }
        return adminMapper.deleteAlias(id, alias.trim());
    }

    // ==================================================================
    // 写：题目挂/摘标签（管理员）
    // ==================================================================

    /** 给题目批量挂标签（仅叶子；幂等）。 */
    @Audit(action = "tag.problem.attach", targetType = "problem", idArg = 0)
    @Transactional
    public int attach(Long problemId, List<Long> tagIds) {
        requireManage();
        if (adminMapper.problemExists(problemId) == 0) {
            throw new ResourceNotFoundException("题目不存在：" + problemId);
        }
        AuditContext.targetId(problemId);
        return tagLibraryService.attach(problemId, tagIds);
    }

    /** 摘除某题上的某标签。 */
    @Audit(action = "tag.problem.detach", targetType = "problem", idArg = 0)
    @Transactional
    public int detach(Long problemId, Long tagId) {
        requireManage();
        if (adminMapper.problemExists(problemId) == 0) {
            throw new ResourceNotFoundException("题目不存在：" + problemId);
        }
        AuditContext.targetId(problemId);
        return tagLibraryService.detach(problemId, tagId);
    }

    // ==================================================================
    // 导入 / 导出（管理员）
    // ==================================================================

    /** 导出为权威标签库同构 JSON（meta + tags[含 aliases]）。 */
    public Map<String, Object> export() {
        requireRead();
        List<Tag> all = loadTags(null);
        all.sort(Comparator.comparing(Tag::getId));
        Map<Long, List<String>> aliases = aliasesFor(all.stream().map(Tag::getId).toList());

        List<Map<String, Object>> tags = new ArrayList<>();
        int aliasTotal = 0;
        for (Tag t : all) {
            List<String> as = aliases.getOrDefault(t.getId(), List.of());
            aliasTotal += as.size();
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", t.getId());
            m.put("name", t.getName());
            m.put("dimension", t.getDimension());
            m.put("parent_id", t.getParentId());
            m.put("path", t.getPath());
            m.put("level", t.getLevel());
            m.put("is_leaf", t.getIsLeaf());
            m.put("sort_order", t.getSortOrder());
            m.put("aliases", as);
            tags.add(m);
        }
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("name", "OJTime OI题目标签库");
        meta.put("version", "export");
        meta.put("total_tags", tags.size());
        meta.put("aliases", aliasTotal);
        meta.put("exported_at", java.time.OffsetDateTime.now().toString());

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("meta", meta);
        out.put("tags", tags);
        return out;
    }

    /** 导入标签库（先全量校验，任一处不合法则整体不写库）。 */
    @Audit(action = "tag.import", targetType = "tag")
    @Transactional
    public TagImportResult importJson(Map<String, Object> body) {
        requireManage();
        TagImportResult result = new TagImportResult();
        List<String> errors = new ArrayList<>();
        if (body == null || !(body.get("tags") instanceof List<?> rawTags)) {
            result.setOk(false);
            result.getErrors().add("导入内容缺少 tags 数组");
            return result;
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> meta = body.get("meta") instanceof Map<?, ?> m
                ? (Map<String, Object>) m : Map.of();

        record Row(Long id, String name, String dimension, Long parentId, String path,
                   Integer level, Boolean isLeaf, Integer sortOrder, List<String> aliases) {
        }
        List<Row> rows = new ArrayList<>();
        Set<Long> ids = new HashSet<>();
        Map<String, Long> dimName = new HashMap<>();
        Map<String, Long> aliasOwner = new HashMap<>();
        Set<String> allNames = new HashSet<>();

        for (Object o : rawTags) {
            if (!(o instanceof Map<?, ?> tm)) {
                errors.add("存在非法标签项（非对象）");
                continue;
            }
            Long id = asLong(tm.get("id"));
            String name = asStr(tm.get("name"));
            String dimension = asStr(tm.get("dimension"));
            if (id == null) {
                errors.add("标签缺少 id：" + name);
                continue;
            }
            if (!ids.add(id)) {
                errors.add("标签 id 重复：" + id);
            }
            if (name == null || name.isBlank()) {
                errors.add("标签 " + id + " 缺少 name");
                name = "";
            }
            if (!TagCategories.isValid(dimension) || dimension == null || dimension.isBlank()) {
                errors.add("标签 " + id + " 维度非法：" + dimension);
            }
            String dn = (dimension + "\u0000" + name.toLowerCase());
            Long prev = dimName.put(dn, id);
            if (prev != null) {
                errors.add("同维度 name 重复：" + dimension + "/" + name);
            }
            allNames.add(name.toLowerCase());
            List<String> aliases = new ArrayList<>();
            if (tm.get("aliases") instanceof List<?> al) {
                for (Object a : al) {
                    if (a != null) {
                        aliases.add(String.valueOf(a).trim());
                    }
                }
            }
            rows.add(new Row(id, name, dimension, asLong(tm.get("parent_id")), asStr(tm.get("path")),
                    asInt(tm.get("level")), asBool(tm.get("is_leaf")), asInt(tm.get("sort_order")), aliases));
        }

        // 别名：全局唯一 + 不与任何 name 重复
        for (Row r : rows) {
            for (String a : new LinkedHashSet<>(r.aliases())) {
                if (a.isEmpty()) {
                    errors.add("标签 " + r.id() + " 存在空别名");
                    continue;
                }
                if (allNames.contains(a.toLowerCase())) {
                    errors.add("别名「" + a + "」与标签名重复（标签 " + r.id() + "）");
                }
                Long owner = aliasOwner.put(a.toLowerCase(), r.id());
                if (owner != null && !owner.equals(r.id())) {
                    errors.add("别名全局重复：「" + a + "」同时属于 " + owner + " 与 " + r.id());
                }
            }
        }
        // 与库内已有数据比对（id 不在导入集中才算冲突）
        for (Row r : rows) {
            Long existName = adminMapper.findTagIdByName(r.dimension(), r.name(), null);
            if (existName != null && !ids.contains(existName)) {
                errors.add("库内已存在同维度标签「" + r.dimension() + "/" + r.name() + "」(id=" + existName + ")");
            }
            for (String a : new LinkedHashSet<>(r.aliases())) {
                Long owner = adminMapper.findTagIdByAlias(a);
                if (owner != null && !ids.contains(owner)) {
                    errors.add("别名「" + a + "」已被库内标签 id=" + owner + " 占用");
                }
                Long nameOwner = adminMapper.findAnyTagIdByName(a, null);
                if (nameOwner != null && !ids.contains(nameOwner)) {
                    errors.add("别名「" + a + "」与库内标签名重复 (id=" + nameOwner + ")");
                }
            }
        }

        result.setTotal(rows.size());
        result.setAliasTotal(rows.stream().mapToInt(r -> r.aliases().size()).sum());

        Integer declTotal = asInt(meta.get("total_tags"));
        Integer declAlias = asInt(meta.get("aliases"));
        if (declTotal != null && declTotal != rows.size()) {
            errors.add("标签总数不符：声明 " + declTotal + "，实际 " + rows.size());
        }
        if (declAlias != null && declAlias != result.getAliasTotal()) {
            errors.add("别名总数不符：声明 " + declAlias + "，实际 " + result.getAliasTotal());
        }

        if (!errors.isEmpty()) {
            result.setOk(false);
            result.setErrors(errors);
            return result;
        }

        int inserted = 0;
        int updated = 0;
        Set<Long> known = new HashSet<>(tagMapper.selectList(null).stream().map(Tag::getId).toList());
        for (Row r : rows) {
            Tag exist = known.contains(r.id()) ? tagMapper.selectById(r.id()) : null;
            Tag t = exist == null ? new Tag() : exist;
            t.setId(r.id());
            t.setName(r.name());
            t.setDimension(r.dimension());
            t.setParentId(r.parentId());
            t.setLevel(shortOf(r.level()));
            t.setIsLeaf(r.isLeaf() == null || r.isLeaf());
            t.setSortOrder(r.sortOrder() == null ? 0 : r.sortOrder());
            t.setPath(r.path() == null ? r.name() : r.path());
            t.setSource("library");
            t.setDeleted(false);
            if (exist == null) {
                tagMapper.insert(t);
                inserted++;
            } else {
                tagMapper.updateById(t);
                updated++;
            }
            adminMapper.deleteAliasesByTag(r.id());
            for (String a : new LinkedHashSet<>(r.aliases())) {
                adminMapper.insertAlias(a, r.id());
            }
        }
        result.setOk(true);
        result.setInserted(inserted);
        result.setUpdated(updated);
        return result;
    }

    // ==================================================================
    // 内部工具
    // ==================================================================

    private static void requireRead() {
        PermissionService.require(PermKeys.PROBLEM_TAG, "无权限查看标签库");
    }

    private static void requireManage() {
        PermissionService.require(PermKeys.PROBLEM_TAG_MANAGE, "仅管理员可维护标签库");
    }

    private List<Tag> loadTags(String dimension) {
        LambdaQueryWrapper<Tag> w = new LambdaQueryWrapper<Tag>().eq(Tag::getDeleted, false);
        if (dimension != null && !dimension.isBlank()) {
            w.eq(Tag::getDimension, dimension);
        }
        return tagMapper.selectList(w);
    }

    private Tag requireTag(Long id) {
        Tag t = id == null ? null : tagMapper.selectById(id);
        if (t == null || Boolean.TRUE.equals(t.getDeleted())) {
            throw new ResourceNotFoundException("标签不存在：" + id);
        }
        return t;
    }

    private Map<Long, List<String>> aliasesFor(List<Long> ids) {
        Map<Long, List<String>> out = new HashMap<>();
        if (ids.isEmpty()) {
            return out;
        }
        Set<Long> keep = new HashSet<>(ids);
        for (TagAlias a : adminMapper.allAliases()) {
            if (keep.contains(a.getTagId())) {
                out.computeIfAbsent(a.getTagId(), k -> new ArrayList<>()).add(a.getAlias());
            }
        }
        return out;
    }

    private Map<Long, Long> counts() {
        Map<Long, Long> counts = new HashMap<>();
        for (TagCountRow r : adminMapper.countActiveProblemsByTag()) {
            counts.put(r.getTagId(), r.getCnt() == null ? 0L : r.getCnt());
        }
        return counts;
    }

    private static Comparator<Tag> siblingOrder() {
        return Comparator.comparingInt((Tag t) -> t.getSortOrder() == null ? 0 : t.getSortOrder())
                .thenComparing(t -> t.getName() == null ? "" : t.getName())
                .thenComparing(t -> t.getId() == null ? 0L : t.getId());
    }

    private List<TagAdminVO> build(Map<Long, List<Tag>> byParent, Long parentId,
                                   Map<Long, List<String>> aliases, Map<Long, Long> counts) {
        List<TagAdminVO> out = new ArrayList<>();
        for (Tag t : byParent.getOrDefault(parentId, List.of())) {
            TagAdminVO vo = toVO(t, aliases.getOrDefault(t.getId(), List.of()),
                    counts.getOrDefault(t.getId(), 0L));
            vo.setChildren(build(byParent, t.getId(), aliases, counts));
            out.add(vo);
        }
        return out;
    }

    private TagAdminVO toVO(Tag t, List<String> aliases, long count) {
        TagAdminVO vo = new TagAdminVO();
        vo.setId(t.getId());
        vo.setName(t.getName());
        vo.setDimension(t.getDimension());
        vo.setParentId(t.getParentId());
        vo.setLevel(t.getLevel() == null ? null : t.getLevel().intValue());
        vo.setIsLeaf(t.getIsLeaf());
        vo.setSortOrder(t.getSortOrder());
        vo.setPath(t.getPath());
        vo.setProblemCount(count);
        vo.setAliases(new ArrayList<>(aliases));
        return vo;
    }

    private boolean matchKeyword(Tag t, String kw, List<String> aliases) {
        if (t.getName() != null && t.getName().toLowerCase().contains(kw)) {
            return true;
        }
        if (t.getPath() != null && t.getPath().toLowerCase().contains(kw)) {
            return true;
        }
        for (String a : aliases) {
            if (a != null && a.toLowerCase().contains(kw)) {
                return true;
            }
        }
        return false;
    }

    private void addAliasInternal(Long tagId, String alias) {
        String a = validateAlias(alias, tagId);
        adminMapper.insertAlias(a, tagId);
    }

    private String validateAlias(String alias, Long selfTagId) {
        String a = alias == null ? "" : alias.trim();
        if (a.isEmpty()) {
            throw new IllegalArgumentException("别名不能为空");
        }
        if (a.length() > MAX_NAME) {
            throw new IllegalArgumentException("别名不能超过 " + MAX_NAME + " 字符：" + a);
        }
        Long nameOwner = adminMapper.findAnyTagIdByName(a, null);
        if (nameOwner != null) {
            Tag t = tagMapper.selectById(nameOwner);
            String n = t == null ? String.valueOf(nameOwner) : t.getName();
            throw new IllegalArgumentException("别名「" + a + "」与标签名「" + n + "」重复，不允许作为别名");
        }
        Long owner = adminMapper.findTagIdByAlias(a);
        if (owner != null && !owner.equals(selfTagId)) {
            Tag t = tagMapper.selectById(owner);
            String n = t == null ? String.valueOf(owner) : t.getName();
            throw new IllegalArgumentException("别名「" + a + "」已被标签「" + n + "」占用");
        }
        return a;
    }

    private void maybeMarkLeaf(Long tagId) {
        if (tagId == null) {
            return;
        }
        Tag parent = tagMapper.selectById(tagId);
        if (parent == null) {
            return;
        }
        if (adminMapper.countChildren(tagId) == 0 && !Boolean.TRUE.equals(parent.getIsLeaf())) {
            adminMapper.updateShape(parent.getId(), true, intOf(parent.getLevel()), parent.getPath());
        }
    }

    private String validateDimension(String dimension) {
        if (dimension == null || dimension.isBlank()) {
            throw new IllegalArgumentException("维度不能为空（knowledge / source / type / year）");
        }
        if (!TagCategories.isValid(dimension)) {
            throw new IllegalArgumentException("维度非法：" + dimension + "（仅 knowledge / source / type / year）");
        }
        return dimension;
    }

    private String validateName(String name) {
        String n = name == null ? "" : name.trim();
        if (n.isEmpty()) {
            throw new IllegalArgumentException("标签名不能为空");
        }
        if (n.length() > MAX_NAME) {
            throw new IllegalArgumentException("标签名不能超过 " + MAX_NAME + " 字符");
        }
        return n;
    }

    /** knowledge 层级：随父节点；顶层用请求值或默认 1；非 knowledge 维度恒为 null。 */
    private Integer resolveLevel(String dimension, Tag parent, Integer reqLevel, Integer current) {
        if (!"knowledge".equals(dimension)) {
            return null;
        }
        if (parent != null) {
            return parent.getLevel() == null ? Integer.valueOf(1) : parent.getLevel().intValue();
        }
        Integer lv = reqLevel != null ? reqLevel : (current != null ? current : 1);
        if (lv < 1 || lv > 3) {
            throw new IllegalArgumentException("层级只能是 1(入门) / 2(提高) / 3(NOI)");
        }
        return lv;
    }

    private static Short shortOf(Integer v) {
        return v == null ? null : v.shortValue();
    }

    private static Integer intOf(Short v) {
        return v == null ? null : v.intValue();
    }

    private static String pathOf(Tag parent, String name) {
        if (parent == null) {
            return name;
        }
        String p = parent.getPath() == null || parent.getPath().isBlank() ? parent.getName() : parent.getPath();
        return p + "/" + name;
    }

    private static Long asLong(Object o) {
        if (o == null) {
            return null;
        }
        if (o instanceof Number n) {
            return n.longValue();
        }
        try {
            return Long.parseLong(String.valueOf(o).trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static Integer asInt(Object o) {
        if (o == null) {
            return null;
        }
        if (o instanceof Number n) {
            return n.intValue();
        }
        try {
            return Integer.parseInt(String.valueOf(o).trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static Boolean asBool(Object o) {
        if (o == null) {
            return null;
        }
        if (o instanceof Boolean b) {
            return b;
        }
        return Boolean.parseBoolean(String.valueOf(o));
    }

    private static String asStr(Object o) {
        return o == null ? null : String.valueOf(o);
    }
}
