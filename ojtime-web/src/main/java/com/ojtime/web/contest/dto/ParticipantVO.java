package com.ojtime.web.contest.dto;

import lombok.Data;

import java.util.List;

/**
 * 参与者 VO（比赛/作业报名列表）。
 */
@Data
public class ParticipantVO {

    private Long userId;

    private String username;

    private String realname;

    /** 该用户在本比赛已提交次数 */
    private Integer submitCount;

    /** 是否计入榜单（阶段183）：false=不计入榜单（仍可提交） */
    private Boolean ranked;

    /** 所属班级名（学生唯一；无班级为 null，阶段185） */
    private String clazzName;

    /** 是否被踢出（阶段183，列入排除名单）：正常参与者恒为 false */
    private Boolean excluded;

    /** 是否来自班级圈定（创建比赛时选择的班级成员；未单独报名） */
    private Boolean fromClazz;
}
