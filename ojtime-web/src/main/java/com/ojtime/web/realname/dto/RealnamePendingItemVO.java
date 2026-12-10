package com.ojtime.web.realname.dto;

import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 待审实名列表项 VO（阶段49）。
 */
@Data
public class RealnamePendingItemVO {

    private Long userId;

    private String username;

    private String realname;

    private Long gradeId;

    private String gradeName;

    private Long clazzId;

    private String clazzName;

    private OffsetDateTime submitAt;
}
