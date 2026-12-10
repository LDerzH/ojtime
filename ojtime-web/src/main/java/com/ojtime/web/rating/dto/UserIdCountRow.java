package com.ojtime.web.rating.dto;

import lombok.Data;

/** 通用的「用户 × 计数」投影。 */
@Data
public class UserIdCountRow {
    private Long userId;
    private Long cnt;
}
