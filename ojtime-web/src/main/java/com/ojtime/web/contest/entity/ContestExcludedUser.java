package com.ojtime.web.contest.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 比赛「踢出（排除）用户」名单（阶段183）。
 *
 * <p>语义：被踢出比赛的参赛人——{@code contest_participant} 记录已被删除，
 * 且其在本比赛的<b>提交不再计入榜单</b>（因为榜单参与者集合会剔除本表内的用户）。
 * 「重新加入」时删除本表记录即可恢复其榜单资格。</p>
 *
 * <p>字段与 {@code schema-stage183-contest-participant-ranked.sql} 保持一致。</p>
 */
@Data
@TableName("contest_excluded_user")
public class ContestExcludedUser {

    private Long contestId;

    private Long userId;

    private OffsetDateTime createdAt;
}
