package com.ojtime.web.reaction.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.ojtime.web.reaction.entity.Reaction;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 点赞 Mapper。
 */
public interface ReactionMapper extends BaseMapper<Reaction> {

    /** 幂等插入（已赞则忽略），返回受影响行数（1=本次新增）。 */
    @Insert("INSERT INTO reaction(target_type, target_id, user_id) "
            + "VALUES (#{type}, #{targetId}, #{userId}) ON CONFLICT (target_type, target_id, user_id) DO NOTHING")
    int insertIgnore(@Param("type") String type, @Param("targetId") Long targetId, @Param("userId") Long userId);

    @Delete("DELETE FROM reaction WHERE target_type = #{type} AND target_id = #{targetId} AND user_id = #{userId}")
    int remove(@Param("type") String type, @Param("targetId") Long targetId, @Param("userId") Long userId);

    @Select("SELECT count(*) FROM reaction WHERE target_type = #{type} AND target_id = #{targetId}")
    long countByTarget(@Param("type") String type, @Param("targetId") Long targetId);

    /** 某用户是否赞过某对象。 */
    @Select("SELECT count(*) FROM reaction WHERE target_type = #{type} AND target_id = #{targetId} AND user_id = #{userId}")
    long existsByUser(@Param("type") String type, @Param("targetId") Long targetId, @Param("userId") Long userId);

    /** 批量：某用户在一批对象里赞过哪些 target_id。 */
    @Select("<script>SELECT target_id FROM reaction WHERE target_type = #{type} AND user_id = #{userId} "
            + "AND target_id IN <foreach collection='ids' item='i' open='(' separator=',' close=')'>#{i}</foreach></script>")
    List<Long> likedIds(@Param("type") String type, @Param("userId") Long userId, @Param("ids") List<Long> ids);

    /** 批量：各 target_id 的赞数。 */
    @Select("<script>SELECT target_id AS tid, count(*) AS c FROM reaction WHERE target_type = #{type} "
            + "AND target_id IN <foreach collection='ids' item='i' open='(' separator=',' close=')'>#{i}</foreach> "
            + "GROUP BY target_id</script>")
    List<java.util.Map<String, Object>> countByTargets(@Param("type") String type, @Param("ids") List<Long> ids);
}
