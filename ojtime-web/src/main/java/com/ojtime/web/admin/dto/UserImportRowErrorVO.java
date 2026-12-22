package com.ojtime.web.admin.dto;

import lombok.Data;

/**
 * 批量导入「校验不通过的行」摘要（阶段37）。
 */
@Data
public class UserImportRowErrorVO {

    /** 物理行号。 */
    private Integer row;

    private String username;

    /** 仅当该用户名对应已存在的账号时返回。 */
    private Long userId;

    /** 原因（非法 / 重复）。 */
    private String reason;

    public UserImportRowErrorVO() {
    }

    public UserImportRowErrorVO(Integer row, String username, String reason) {
        this.row = row;
        this.username = username;
        this.reason = reason;
    }
}
