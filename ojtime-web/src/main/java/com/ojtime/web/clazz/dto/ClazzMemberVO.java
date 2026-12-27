package com.ojtime.web.clazz.dto;

import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 班级成员 VO。
 *
 * <p>阶段68：<b>弃用</b> {@code clazz_member.role}，改为按「身份权限点」判定——
 * {@code teacher} = 该用户持 {@code identity.teacher}/{@code identity.admin}。</p>
 */
@Data
public class ClazzMemberVO {

    private Long userId;

    private String username;

    private String realname;

    /** 文化课班级（行政班，自由文本；可空）。 */
    private String cultureClass;

    /** 是否为教师/管理员（持身份标识点）；由身份权限点判定，不再读 clazz_member.role。 */
    private boolean teacher;

    private OffsetDateTime joinedAt;
}
