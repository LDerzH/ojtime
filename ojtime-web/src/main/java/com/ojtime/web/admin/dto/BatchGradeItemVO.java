package com.ojtime.web.admin.dto;

import lombok.Data;

/**
 * 批量设置年级的单人结果（阶段25）。
 */
@Data
public class BatchGradeItemVO {

    private String username;

    /** 是否成功 */
    private boolean ok;

    /** 结果说明（成功 / 用户不存在 等） */
    private String message;
}
