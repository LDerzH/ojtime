package com.ojtime.web.realname.dto;

import lombok.Data;

/**
 * 提交实名认证请求体（阶段49）。
 */
@Data
public class RealnameSubmitRequest {

    /** 真实姓名（必填） */
    private String realname;

    /** 校区 id（可选；多校区改造 R5：实名表单「校区→年级→班」三级联动） */
    private Long campusId;

    /** 年级 id（必填，须为启用中的年级字典项） */
    private Long gradeId;

    /** 班级 id（可选；填写后会加入该教学班） */
    private Long clazzId;

    /** 文化课班级（可选，行政班自由文本，≤32 字）。 */
    private String cultureClass;
}
