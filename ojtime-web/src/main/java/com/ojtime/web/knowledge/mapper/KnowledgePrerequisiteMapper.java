package com.ojtime.web.knowledge.mapper;

import com.ojtime.web.knowledge.entity.KnowledgePrerequisite;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 知识点前置关系 Mapper（复合主键，自定义 SQL）。
 */
public interface KnowledgePrerequisiteMapper {

    /** 新增前置关系（幂等）。 */
    @Insert("INSERT INTO knowledge_prerequisite(tag_id, prerequisite_tag_id) " +
            "VALUES(#{tagId}, #{prerequisiteTagId}) ON CONFLICT DO NOTHING")
    int insertPrereq(@Param("tagId") Long tagId, @Param("prerequisiteTagId") Long prerequisiteTagId);

    /** 删除一条前置关系。 */
    @Delete("DELETE FROM knowledge_prerequisite " +
            "WHERE tag_id = #{tagId} AND prerequisite_tag_id = #{prerequisiteTagId}")
    int deletePrereq(@Param("tagId") Long tagId, @Param("prerequisiteTagId") Long prerequisiteTagId);

    /** 删除某知识点的全部前置关系（作为后继或被依赖）。 */
    @Delete("DELETE FROM knowledge_prerequisite " +
            "WHERE tag_id = #{tagId} OR prerequisite_tag_id = #{tagId}")
    int deleteByTag(@Param("tagId") Long tagId);

    /** 全部前置关系。 */
    @Select("SELECT tag_id, prerequisite_tag_id FROM knowledge_prerequisite")
    List<KnowledgePrerequisite> listAll();
}
