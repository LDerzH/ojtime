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

    /** 文化课班级（行政班，自由文本；可空）。 */
    private String cultureClass;

    private OffsetDateTime submitAt;
}
