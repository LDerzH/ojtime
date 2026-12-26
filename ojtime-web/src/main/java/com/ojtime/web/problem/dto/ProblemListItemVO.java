package com.ojtime.web.problem.dto;

import lombok.Data;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 题目列表项 VO（不含题面/答案数据，仅列表展示字段 + 标签名）。
 */
@Data
public class ProblemListItemVO {

    private Long id;

    private String pid;

    /** Only visible to staff selecting or managing problems. */
    private String dataIssue;

    private String title;

    private Integer difficulty;

    private Integer timeMs;

    private Integer memoryKb;

    private String type;

    /** 题目总分（默认 100），测试数据管理里默认分数分配的依据 */
    private Integer totalScore;

    private Boolean isPublic;

    private List<String> tags = new ArrayList<>();

    private OffsetDateTime updatedAt;

    /** 通过人数（去重用户 AC 数）。 */
    private Long acCount;

    /** 总尝试次数（该题全部提交）。 */
    private Long submitCount;

    /** 上传者（题目 owner 用户名）。 */
    private String ownerName;

    /** 上传者真实姓名（按可见性规则裁剪：教师/管理员可见或上传者是老师时返回真名，否则 null） */
    private String ownerRealname;

    /** 题目 owner 用户 id（用于前端跳个人页）。 */
    private Long ownerId;

    /** 所属校区 id（多校区 R7：前端据此判定 problem.edit.campus 是否可写本题） */
    private Long campusId;

    /** 当前用户在该题的提交状态：AC / 最高分数字 / null（未登录或未提交） */
    private String myStatus;
}
