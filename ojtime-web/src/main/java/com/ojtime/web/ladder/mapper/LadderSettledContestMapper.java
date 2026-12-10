package com.ojtime.web.ladder.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.ojtime.web.ladder.entity.LadderSettledContest;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 天梯已结算比赛标记 Mapper。 */
@Mapper
public interface LadderSettledContestMapper extends BaseMapper<LadderSettledContest> {

    /**
     * 占位（幂等认领）：插入已结算标记；若该比赛已存在则不做任何事。
     *
     * @return 1 = 认领成功（此前未结算），0 = 已被（并发）结算
     */
    @Insert("INSERT INTO ladder_settled_contest(contest_id, participants, applied, note, computed_at) "
            + "VALUES (#{contestId}, #{participants}, #{applied}, #{note}, now()) "
            + "ON CONFLICT (contest_id) DO NOTHING")
    int claim(@Param("contestId") Long contestId,
              @Param("participants") Integer participants,
              @Param("applied") boolean applied,
              @Param("note") String note);
}
