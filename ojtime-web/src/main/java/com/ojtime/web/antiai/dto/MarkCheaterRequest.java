package com.ojtime.web.antiai.dto;

import lombok.Data;

/**
 * 手动标记作弊者请求。
 */
@Data
public class MarkCheaterRequest {

    /** 标记原因 */
    private String reason;
}
