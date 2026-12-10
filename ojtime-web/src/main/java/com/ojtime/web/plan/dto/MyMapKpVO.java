package com.ojtime.web.plan.dto;

import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 学生端「我的知识点地图」单行（方案 §3.2 ③）。
 * 无 student_kp 行的知识点合成 unlearned 虚拟行，hintText 服务端按四态中文规则生成。
 */
@Data
public class MyMapKpVO {

    private Long kpId;
    private String name;
    private Integer sortOrder;
    /** unlearned / learning / retest / mastered。 */
    private String state;
    private OffsetDateTime stateSince;
    private Integer solved;
    private Integer solvedAdv;
    private OffsetDateTime retestDueAt;
    /** 服务端生成的「还差什么」中文提示。 */
    private String hintText;
}
