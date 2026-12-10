package com.ojtime.web.clazz.dto;

import lombok.Data;

/** 保存上课时间的单个时间段（请求体元素）。 */
@Data
public class ClassScheduleSaveItem {

    /** 1=周一 … 7=周日 */
    private Integer dayOfWeek;

    /** "HH:mm" */
    private String startTime;

    /** "HH:mm" */
    private String endTime;
}
