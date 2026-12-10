package com.ojtime.web.plan.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.ojtime.web.plan.entity.KpPrereq;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/** 知识点前置关系 Mapper（环检测在应用层 DFS，保存时全量替换某点的前置边）。 */
public interface KpPrereqMapper extends BaseMapper<KpPrereq> {

    /** 删除某知识点的全部前置边（全量替换的第一步）。 */
    @Delete("DELETE FROM kp_prereq WHERE kp_id = #{kpId}")
    int deleteByKpId(@Param("kpId") Long kpId);

    /** 删除与该知识点相关的所有边（它作为下游或前置），删除知识点时清理。 */
    @Delete("DELETE FROM kp_prereq WHERE kp_id = #{kpId} OR prereq_kp_id = #{kpId}")
    int deleteAllByKp(@Param("kpId") Long kpId);

    /** 某知识点的全部前置 id（开放检查：多前置必须全部 mastered/retest 才放行）。 */
    @Select("SELECT prereq_kp_id FROM kp_prereq WHERE kp_id = #{kpId}")
    List<Long> prereqIdsOf(@Param("kpId") Long kpId);

    /** 以某知识点为前置的全部下游 id（openDownstream 链路收敛用）。 */
    @Select("SELECT kp_id FROM kp_prereq WHERE prereq_kp_id = #{prereqKpId}")
    List<Long> dependentIdsOf(@Param("prereqKpId") Long prereqKpId);
}
