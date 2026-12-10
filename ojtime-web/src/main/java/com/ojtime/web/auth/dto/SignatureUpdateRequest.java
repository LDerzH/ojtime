package com.ojtime.web.auth.dto;

import lombok.Data;

/**
 * 修改个性签名请求体（151 · {@code PUT /api/auth/signature}）。
 */
@Data
public class SignatureUpdateRequest {

    /** 个性签名（≤140 字；trim 后为空 = 清空）。 */
    private String signature;
}
