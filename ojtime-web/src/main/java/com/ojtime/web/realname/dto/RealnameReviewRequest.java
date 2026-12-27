package com.ojtime.web.realname.dto;

import lombok.Data;

/**
 * 审核（通过 / 拒绝）请求体（阶段49）。
 *
 * <p>通过时可携带纠正后的 realname / gradeId / clazzId（改派后再通过，用于纠正错选）；
 * 拒绝时用 reason。</p>
 */
@Data
public class RealnameReviewRequest {

    /** 纠正后的真实姓名（可选，通过时生效） */
    private String realname;

    /** 纠正后的年级 id（可选，通过时生效） */
    private Long gradeId;

    /** 纠正后的班级 id（可选，通过时生效；会加入该教学班） */
    private Long clazzId;

    /** 文化课班级（可选，代实名/通过时生效，≤32 字）。 */
    private String cultureClass;

    /** 拒绝理由（拒绝时建议填写） */
    private String reason;
}
