package com.ojtime.web.clazz.dto;

import lombok.Data;

/** 教学班上课时间段。 */
@Data
public class ClassScheduleVO {

    private Long id;

    /** 1=周一 … 7=周日 */
    private Integer dayOfWeek;

    /** 中文星期，如「周二」 */
    private String dayLabel;

    /** "HH:mm" */
    private String startTime;

    /** "HH:mm" */
    private String endTime;
}
