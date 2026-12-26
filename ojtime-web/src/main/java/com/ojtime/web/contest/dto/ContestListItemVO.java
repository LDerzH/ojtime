package com.ojtime.web.contest.dto;

import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 比赛/作业列表项 VO。
 */
@Data
public class ContestListItemVO {

    private Long id;

    private String title;

    private String kind;

    private String homeworkAudience;

    private String rule;

    private OffsetDateTime beginAt;

    private OffsetDateTime endAt;

    private Boolean isPublic;

    private Boolean allowRegister;

    /** 班级范围参与：指定班级 id */
    private Long clazzId;

    /** 关联班级 id 列表（多班）。 */
    private java.util.List<Long> clazzIds;

    /** 运行状态：upcoming / running / ended */
    private String status;

    private Integer problemCount;

    private Integer participantCount;

    /** 横幅图片 URL（可空） */
    private String bannerUrl;

    /** 所属校区 id（多校区 R8：前端判定 contest.edit.any 是否在本校区） */
    private Long campusId;

    /** 创建者用户 id（多校区 R8：前端行内判定 contest.edit.own） */
    private Long ownerId;
}
