package com.ojtime.web.badge.dto;

import lombok.Data;

import java.util.List;

/**
 * 批量授予 / 收回徽章请求体：按用户名列表操作。
 */
@Data
public class BadgeGrantRequest {

    private List<String> usernames;
}
