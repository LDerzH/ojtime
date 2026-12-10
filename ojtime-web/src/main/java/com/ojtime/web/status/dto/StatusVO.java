package com.ojtime.web.status.dto;

import lombok.Data;

import java.util.List;

/** 站点实时状态聚合。 */
@Data
public class StatusVO {

    /** 评测机状态 */
    private JoVO jo;

    /** 评测队列 */
    private QueueVO queue;

    /** 编译器列表 */
    private List<CompilerVO> compilers;

    /** 今日统计 */
    private TodayVO today;

    /** 当前判题并发数 */
    private Integer concurrency;

    /** 生成时间（ISO-8601） */
    private String generatedAt;
}
