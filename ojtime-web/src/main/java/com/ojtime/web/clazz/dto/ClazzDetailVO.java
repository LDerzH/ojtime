package com.ojtime.web.clazz.dto;

import lombok.Data;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 班级详情 VO（含成员列表、当前用户角色）。
 */
@Data
public class ClazzDetailVO {

    private Long id;

    private String name;

    private String description;

    private Long ownerId;

    private String ownerUsername;

    /** 所属年级 id / 名（阶段49；可空） */
    private Long gradeId;
    private String gradeName;

    private Integer memberCount;

    /** 当前用户是否班级创建者 */
    private Boolean isOwner;

    /**
     * 当前用户在班内角色：owner / teacher / student；非成员为 null。
     *
     * <p>阶段68：改为按「身份权限点」判定（owner 由 owner_id，teacher 由
     * {@code identity.teacher}/{@code identity.admin}），不再读 {@code clazz_member.role}。</p>
     */
    private String myRole;

    private OffsetDateTime createdAt;

    /**
     * 班级功能开关（阶段68）：feature → 是否开启；仅教师/管理员可见（学生成员为 null）。
     */
    private Map<String, Boolean> features;

    /** 上课时间段（每周几 + 起止时间，可多条）。 */
    private List<ClassScheduleVO> schedules = new ArrayList<>();

    private List<ClazzMemberVO> members = new ArrayList<>();
}
