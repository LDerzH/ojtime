package com.ojtime.web.contest.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.ojtime.web.contest.entity.ContestProblem;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Param;

/**
 * 比赛-题目关联 Mapper。
 */
public interface ContestProblemMapper extends BaseMapper<ContestProblem> {

    /** 删除某比赛的全部题目关联（编辑时全量重写）。 */
    @Delete("DELETE FROM contest_problem WHERE contest_id = #{contestId}")
    int deleteByContestId(@Param("contestId") Long contestId);
}
