package com.ojtime.web.contest.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 比赛/作业 参与者（报名 / 指定用户）。字段与 03-数据库设计.sql 一致。
 */
@Data
@TableName("contest_participant")
public class ContestParticipant {

    private Long contestId;

    private Long userId;

    private OffsetDateTime joinedAt;

    /** 是否计入榜单（阶段183）：false=不计入榜单，但仍可提交；缺省 true。 */
    private Boolean ranked;
}
