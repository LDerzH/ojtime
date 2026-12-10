package com.ojtime.web.coin.dto;

import lombok.Data;

/**
 * 用户互赠哇点请求体（登录）。
 */
@Data
public class GiftRequest {

    /** 接收人用户名 */
    private String toUsername;

    /** 赠送金额（正数） */
    private Integer amount;

    /** 赠言（可选） */
    private String message;
}
