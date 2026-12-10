package com.ojtime.web.coin.dto;

import lombok.Data;

/**
 * 用户运势绑定视图。
 */
@Data
public class CheckinUserLuckVO {

    private Long id;
    private Long userId;
    private String username;
    /** 0~6 内置档；>=100 自定义 */
    private Integer tierValue;
    private String tierName;
    private String tierColor;
    private String tierDesc;
    /** PERMANENT | ONCE */
    private String mode;
    private String targetDate;
    private Boolean enabled;
    private String remark;
    private String createdAt;
}
