package com.ojtime.web.teachplan.dto;

import lombok.Data;

/**
 * 阶段推进 / 生成下一阶段训练 请求体（156 Slice2）。
 *
 * <p>advance 时 {@code generateNext=true} 表示推进后顺便生成下一阶段训练；
 * generate-next 接口忽略 {@code generateNext}。</p>
 */
@Data
public class StageAdvanceRequest {
    private Boolean generateNext;
    /** 生成时模式：ai | rule | auto（可空=auto）。 */
    private String mode;
    /** 生成的训练标题（可空=用阶段名）。 */
    private String title;
    private Integer lessonCount;
    private Integer problemsPerLesson;
}
