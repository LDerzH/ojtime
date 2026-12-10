package com.ojtime.web.taglib.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.ojtime.web.taglib.dto.TagAliasRow;
import com.ojtime.web.taglib.dto.TagCountRow;
import com.ojtime.web.taglib.dto.TagSearchHit;
import com.ojtime.web.taglib.entity.Tag;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/** 规范标签主表 Mapper（表 tag）。 */
public interface TagMapper extends BaseMapper<Tag> {

    /** 按 name / 别名模糊搜索（大小写不敏感）。 */
    @Select("SELECT t.id, t.name, t.dimension, t.is_leaf, t.path, 'name' AS matched_on, t.name AS matched_text "
            + "FROM tag t WHERE t.deleted = false AND lower(t.name) LIKE lower(concat('%', #{q}, '%')) "
            + "UNION "
            + "SELECT t.id, t.name, t.dimension, t.is_leaf, t.path, 'alias' AS matched_on, a.alias AS matched_text "
            + "FROM tag_alias a JOIN tag t ON t.id = a.tag_id "
            + "WHERE t.deleted = false AND lower(a.alias) LIKE lower(concat('%', #{q}, '%'))")
    List<TagSearchHit> search(@Param("q") String q);

    /** 每个标签关联的在用题数。 */
    @Select("SELECT o.tag_id AS \"tagId\", count(DISTINCT o.problem_id) AS cnt "
            + "FROM problem_tag o JOIN problem p ON p.id = o.problem_id AND p.deleted = false "
            + "GROUP BY o.tag_id")
    List<TagCountRow> countActiveProblemsByTag();

    /** 某标签的别名列表。 */
    @Select("SELECT alias FROM tag_alias WHERE tag_id = #{tagId} ORDER BY alias")
    List<String> aliasesOf(@Param("tagId") Long tagId);

    /** 全部别名（未删除标签的；用于整表构建「别名 → 标签 id」索引）。 */
    @Select("SELECT a.alias AS alias, a.tag_id AS tagId FROM tag_alias a "
            + "JOIN tag t ON t.id = a.tag_id WHERE t.deleted = false")
    List<TagAliasRow> allAliases();

    /**
     * 把给定标签 id 集合扩展为「自身 + 全部后代」的 id 集合（递归）。
     * 用于题库按父标签筛选：题意上题目只挂叶子，选父节点应命中其后代叶子。
     */
    @Select("<script>"
            + "WITH RECURSIVE d AS ("
            + "  SELECT id FROM tag WHERE id IN "
            + "  <foreach collection='ids' item='i' open='(' separator=',' close=')'>#{i}</foreach>"
            + "  UNION ALL SELECT c.id FROM tag c JOIN d ON c.parent_id = d.id"
            + ") SELECT DISTINCT id FROM d"
            + "</script>")
    List<Long> expandToDescendants(@Param("ids") List<Long> ids);
}
