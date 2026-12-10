package com.ojtime.web.clazz.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 教学班上课时间（表 class_schedule）：一个班级可有多个「每周几 + 时间段」。
 *
 * <p>dayOfWeek：1=周一 … 7=周日；startTime/endTime 为 "HH:mm"。</p>
 */
@Data
@TableName("class_schedule")
public class ClassSchedule {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long classId;

    private Integer dayOfWeek;

    private String startTime;

    private String endTime;

    private OffsetDateTime createdAt;

    private OffsetDateTime updatedAt;
}
