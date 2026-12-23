package com.ojtime.web.contest.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.ojtime.web.contest.entity.ContestClazz;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/** 比赛/作业 × 班级 Mapper（表 contest_clazz）。 */
public interface ContestClazzMapper extends BaseMapper<ContestClazz> {

    /** 某比赛关联的全部班级 id。 */
    @Select("SELECT clazz_id FROM contest_clazz WHERE contest_id = #{contestId}")
    List<Long> selectClazzIds(@Param("contestId") Long contestId);

    @Select("""
            SELECT link.clazz_id FROM contest_clazz link JOIN clazz c ON c.id = link.clazz_id
            WHERE link.contest_id = #{contestId} AND NOT c.deleted
            """)
    List<Long> selectActiveClazzIds(@Param("contestId") Long contestId);
}
