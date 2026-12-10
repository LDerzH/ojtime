package com.ojtime.web.badge.dto;

import lombok.Data;

import java.util.List;

/**
 * 设置佩戴徽章请求体：keys 为徽章 key 列表（最多 3 枚，只接受已获得的）。
 */
@Data
public class DisplayedRequest {

    private List<String> keys;
}
