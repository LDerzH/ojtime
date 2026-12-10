package com.ojtime.web.contestmode.dto;

import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 比赛模式学生列表项 VO。
 */
@Data
public class ContestModeUserVO {

    private Long userId;

    private String username;

    private String realname;

    /** 年级/班级（可选） */
    private String grade;

    private String school;

    /** 加入时间 */
    private OffsetDateTime joinedAt;
}
