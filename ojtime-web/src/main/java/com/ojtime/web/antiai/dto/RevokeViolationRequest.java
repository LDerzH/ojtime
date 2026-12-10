package com.ojtime.web.antiai.dto;

import lombok.Data;

/**
 * 撤销作弊处罚请求。
 */
@Data
public class RevokeViolationRequest {

    /** 撤销原因（可选） */
    private String reason;
}
