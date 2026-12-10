package com.ojtime.web.admin.dto;

import lombok.Data;

/**
 * 批量操作的失败明细项（阶段100）。参照 {@code BatchRolesItemVO} 风格。
 */
@Data
public class BatchItemVO {

    /** 目标 id（用户 id / 题目 id / 私信 id）。 */
    private Long id;

    /** 失败原因。 */
    private String reason;
}
