package com.ojtime.web.admin.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 用户完整详情（管理端点击用户名弹窗展示）。
 *
 * <p>聚合账号 / 身份 / 数据统计三大块，供名册页只读展示。</p>
 */
@Data
public class AdminUserDetailVO {

    // ---- 账号 ----
    private Long id;
    private String username;
    private String email;
    /** 0=正常 1=禁用 */
    private Integer status;
    private String createdAt;
    private String lastLoginAt;

    // ---- 身份 ----
    private String realname;
    /** 0未提交 1待审 2通过 3拒绝 */
    private Integer realnameStatus;
    private String realnameStatusLabel;
    private String grade;
    private Long gradeId;
    private List<String> clazzNames = new ArrayList<>();
    private String cultureClass;
    private List<String> roles = new ArrayList<>();
    private Boolean isOwner;
    private Boolean isSystem;
    private Boolean isTeacher;
    private Boolean isStaff;

    // ---- 数据统计 ----
    /** 哇点余额 */
    private Long coinBalance;
    /** 累计获得哇点 */
    private Long coinTotal;
    /** 提交总数 */
    private Long submitCount;
    /** 通过数（AC 次数） */
    private Long acceptedCount;
    /** 去重 AC 题目数 */
    private Long solvedCount;
    /** 签到累计天数 */
    private Long checkinDays;
    /** 连续签到天数 */
    private Integer checkinContinuous;
    /** AI 额度池剩余（哇点兑换） */
    private Integer aiCreditRemain;
    /** 徽章数 */
    private Long badgeCount;

    // ---- 其他 ----
    private String signature;
    private Integer renameCount;
}
