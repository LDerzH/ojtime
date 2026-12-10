package com.ojtime.web.taglib.mapper;

import com.ojtime.web.taglib.dto.TagCountRow;
import com.ojtime.web.taglib.dto.TaggedProblemVO;
import com.ojtime.web.taglib.entity.TagAlias;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

/**
 * 标签库「管理」专用 Mapper（表 {@code tag} / {@code tag_alias} / {@code problem_tag}）。
 *
 * <p>与只读的 {@link TagMapper} 分开，专门服务后台「标签库管理」页：
 * 别名全量、冲突检测、引用计数、后代 id、路径前缀重写、挂题列表等。
 * 所有查询默认带 {@code deleted = false}。</p>
 */
public interface TagAdminMapper {

    /** 人工新建标签用的下一个 id（序列 {@code tag_id_seq}，自 400 起）。 */
    @Select("SELECT nextval('tag_id_seq')")
    Long nextId();

    /** 全量别名（一次取完，避免树渲染 N+1）。 */
    @Select("SELECT alias, tag_id AS tagId FROM tag_alias ORDER BY alias")
    List<TagAlias> allAliases();

    /** 每个标签关联的在用题数（同只读口径）。 */
    @Select("SELECT o.tag_id AS \"tagId\", count(DISTINCT o.problem_id) AS cnt "
            + "FROM problem_tag o JOIN problem p ON p.id = o.problem_id AND p.deleted = false "
            + "GROUP BY o.tag_id")
    List<TagCountRow> countActiveProblemsByTag();

    /** 某标签直接挂载的题目数（不含已删题）。 */
    @Select("SELECT count(*) FROM problem_tag o JOIN problem p ON p.id = o.problem_id AND p.deleted = false "
            + "WHERE o.tag_id = #{tagId}")
    long countActiveProblems(@Param("tagId") Long tagId);

    /** 某标签的原始关联行数（含已删题，删除拦截用）。 */
    @Select("SELECT count(*) FROM problem_tag WHERE tag_id = #{tagId}")
    long countProblemRefs(@Param("tagId") Long tagId);

    /**
     * 训练侧引用：知识点前置关系（删除拦截用）。
     *
     * <p>注：{@code mastery_snapshot} / {@code remedial_pack} 两张表已随 plan 模块整体下线
     * （2026-09-28），本查询不再引用，避免 500；仅保留仍然存在的
     * {@code knowledge_prerequisite}。</p>
     */
    @Select("SELECT count(*) FROM knowledge_prerequisite WHERE tag_id = #{tagId} "
            + "        OR prerequisite_tag_id = #{tagId}")
    long countTrainingRefs(@Param("tagId") Long tagId);

    /** 直接子节点数。 */
    @Select("SELECT count(*) FROM tag WHERE parent_id = #{tagId} AND deleted = false")
    long countChildren(@Param("tagId") Long tagId);

    /** 同层最大排序号（追加用）。 */
    @Select("SELECT COALESCE(max(sort_order), -1) FROM tag WHERE dimension = #{dimension} AND deleted = false "
            + "AND ((parent_id IS NULL AND CAST(#{parentId} AS bigint) IS NULL) OR parent_id = #{parentId})")
    int maxSortOrder(@Param("dimension") String dimension, @Param("parentId") Long parentId);

    /** 某维度下按 name 精确匹配的标签 id（大小写不敏感）。 */
    @Select("SELECT id FROM tag WHERE dimension = #{dimension} AND lower(name) = lower(#{name}) "
            + "AND deleted = false AND (CAST(#{excludeId} AS bigint) IS NULL OR id <> #{excludeId}) LIMIT 1")
    Long findTagIdByName(@Param("dimension") String dimension, @Param("name") String name,
                         @Param("excludeId") Long excludeId);

    /** 全库任意维度按 name 精确匹配的标签 id（别名禁与 name 重复）。 */
    @Select("SELECT id FROM tag WHERE lower(name) = lower(#{name}) AND deleted = false "
            + "AND (CAST(#{excludeId} AS bigint) IS NULL OR id <> #{excludeId}) LIMIT 1")
    Long findAnyTagIdByName(@Param("name") String name, @Param("excludeId") Long excludeId);

    /** 按别名（不区分大小写）找占用它的标签 id。 */
    @Select("SELECT tag_id FROM tag_alias WHERE lower(alias) = lower(#{alias}) LIMIT 1")
    Long findTagIdByAlias(@Param("alias") String alias);

    /** 新增别名（幂等）。 */
    @Insert("INSERT INTO tag_alias(alias, tag_id) VALUES(#{alias}, #{tagId}) "
            + "ON CONFLICT DO NOTHING")
    int insertAlias(@Param("alias") String alias, @Param("tagId") Long tagId);

    /** 删除某标签下的某别名（大小写不敏感）。 */
    @Delete("DELETE FROM tag_alias WHERE tag_id = #{tagId} AND lower(alias) = lower(#{alias})")
    int deleteAlias(@Param("tagId") Long tagId, @Param("alias") String alias);

    /** 清空某标签的全部别名（编辑整体替换 / 删除用）。 */
    @Delete("DELETE FROM tag_alias WHERE tag_id = #{tagId}")
    int deleteAliasesByTag(@Param("tagId") Long tagId);

    /** 某标签自身 + 全部后代 id（递归）。 */
    @Select("WITH RECURSIVE d AS ("
            + "  SELECT id FROM tag WHERE id = #{tagId} "
            + "  UNION ALL SELECT c.id FROM tag c JOIN d ON c.parent_id = d.id"
            + ") SELECT id FROM d WHERE id <> #{tagId}")
    List<Long> descendantIds(@Param("tagId") Long tagId);

    /** 批量重写路径前缀（改名/移父时同步后代；调用前先将自身 path 改成新前缀）。 */
    @Update("UPDATE tag SET path = #{newPrefix} || substr(path, length(#{oldPrefix}) + 1), updated_at = now() "
            + "WHERE path = #{oldPrefix} OR path LIKE #{oldPrefix} || '/%'")
    int updatePathPrefix(@Param("oldPrefix") String oldPrefix, @Param("newPrefix") String newPrefix);

    /** 更新节点的叶子标记 / 层级 / 路径（父节点增删子节点后同步）。 */
    @Update("UPDATE tag SET is_leaf = #{isLeaf}, level = #{level}, path = #{path}, updated_at = now() WHERE id = #{id}")
    int updateShape(@Param("id") Long id, @Param("isLeaf") boolean isLeaf,
                    @Param("level") Integer level, @Param("path") String path);

    /** 把 rootId 的整棵子树（不含自身）的 level 统一为新值（knowledge 维度移父/改层级时用）。 */
    @Update("WITH RECURSIVE d AS ("
            + "  SELECT id FROM tag WHERE parent_id = #{rootId} "
            + "  UNION ALL SELECT c.id FROM tag c JOIN d ON c.parent_id = d.id"
            + ") UPDATE tag SET level = #{level}, updated_at = now() WHERE id IN (SELECT id FROM d)")
    int updateSubtreeLevel(@Param("rootId") Long rootId, @Param("level") Integer level);

    /** 某标签下挂的题目（默认只看未删除题）。 */
    @Select("<script>SELECT p.id, p.pid, p.title, p.difficulty, p.deleted "
            + "FROM problem_tag r JOIN problem p ON p.id = r.problem_id "
            + "WHERE r.tag_id = #{tagId} "
            + "<if test='!includeDeleted'> AND p.deleted = false</if> "
            + "ORDER BY p.deleted, p.id</script>")
    List<TaggedProblemVO> problemsOfTag(@Param("tagId") Long tagId, @Param("includeDeleted") boolean includeDeleted);

    /** 题目是否存在（挂标签前校验，给明确 404 文案）。 */
    @Select("SELECT count(*) FROM problem WHERE id = #{problemId}")
    long problemExists(@Param("problemId") Long problemId);
}
