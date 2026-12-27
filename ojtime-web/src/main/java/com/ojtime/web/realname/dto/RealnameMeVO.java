package com.ojtime.web.realname.dto;

import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 「我的实名认证」VO（阶段49）。
 */
@Data
public class RealnameMeVO {

    private Long userId;

    private String username;

    /** 真实姓名（已提交 / 已通过时非空） */
    private String realname;

    /** 0=未提交 1=待审核 2=已通过 3=已拒绝 */
    private Integer status;

    /** 状态中文名 */
    private String statusLabel;

    /** 年级 id / 名 */
    private Long gradeId;
    private String gradeName;

    /** 所选班级 id / 名（取本人一个班级成员关系；可能为 null） */
    private Long clazzId;
    private String clazzName;

    /** 文化课班级（行政班，自由文本；可空）。 */
    private String cultureClass;

    private OffsetDateTime submitAt;

    private OffsetDateTime reviewAt;

    /** 审核人 user id / 用户名 */
    private Long reviewBy;
    private String reviewerName;

    /** 拒绝理由（status=3 时非空） */
    private String rejectReason;

    /** 是否已通过实名 */
    private Boolean passed;

    /** 是否豁免实名门禁（站点所有者 / 拥有 user.manage / realname.review） */
    private Boolean exempt;
}
