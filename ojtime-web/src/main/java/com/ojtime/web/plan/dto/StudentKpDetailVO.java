package com.ojtime.web.plan.dto;

import lombok.Data;

import java.util.List;

/**
 * 单生单点详情（方案 §3.3 ⑩，B3 先给状态 + 日志 + 计数；
 * task_item 历史 / record 简表在 B4/B6 补，help_use 第二步补）。
 */
@Data
public class StudentKpDetailVO {

    private Long studentId;

    private String username;

    private String realname;

    private Long kpId;

    private String kpName;

    /** 状态行（无行时为合成 unlearned 视图，virtual=true）。 */
    private StudentKpStateVO state;

    /** 当前页日志（最新在前）。 */
    private List<StudentKpLogVO> logs;

    private long logTotal;

    private int page;

    private int size;
}
