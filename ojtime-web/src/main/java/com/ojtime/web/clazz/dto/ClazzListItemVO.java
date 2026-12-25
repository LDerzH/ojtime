package com.ojtime.web.clazz.dto;

import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 班级列表项 VO。
 */
@Data
public class ClazzListItemVO {

    private Long id;

    private String name;

    private String description;

    private Long ownerId;

    private String ownerUsername;

    /** 所属年级 id / 名（阶段49；可空） */
    private Long gradeId;
    private String gradeName;

    /** 所属校区（多校区改造 R5b） */
    private Long campusId;
    private String campusName;

    private Integer memberCount;

    /** 学生成员数（排除教师/管理员，阶段206）：供前端下拉过滤「只有老师的班级」。 */
    private Integer studentCount;

    /** 任课教师（班级创建者 + 班内教师/管理员）用户名列表（阶段68）。 */
    private java.util.List<String> teacherUsernames = java.util.List.of();
    private java.util.List<Teacher> teachers = java.util.List.of();

    public record Teacher(Long userId, String username) {}

    /** 当前用户角色：owner / teacher / student */
    private String myRole;

    private OffsetDateTime createdAt;
}
