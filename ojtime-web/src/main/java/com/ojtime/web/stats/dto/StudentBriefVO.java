package com.ojtime.web.stats.dto;

import lombok.Data;

/**
 * 学生简表（训练矩阵行头 / 班级学生名单）。
 */
@Data
public class StudentBriefVO {

    private Long id;

    private String username;

    private String realname;
}
