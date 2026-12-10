package com.ojtime.web.contest.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/** 比赛/作业 × 班级（多对多，表 {@code contest_clazz}）。 */
@Data
@TableName("contest_clazz")
public class ContestClazz {

    private Long contestId;

    private Long clazzId;
}
