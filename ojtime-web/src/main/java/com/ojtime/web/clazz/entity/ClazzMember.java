package com.ojtime.web.clazz.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 班级成员。字段与 03-数据库设计.sql 一致（clazz_user 更名为 clazz_member）。
 *
 * <p>role：0=学生 1=教师/助教。</p>
 */
@Data
@TableName("clazz_member")
public class ClazzMember {

    private Long clazzId;

    private Long userId;

    /** 0=学生 1=教师/助教 */
    private Integer role;

    private OffsetDateTime joinedAt;
}
