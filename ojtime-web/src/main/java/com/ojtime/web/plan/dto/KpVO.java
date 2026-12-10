package com.ojtime.web.plan.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 知识点视图（B2 教练端）。
 *
 * <p>{@code problemCount} 只统计未删除题目的标注；删除保护提示还会带上
 * {@code studentStateCount}（有掌握状态的学生行数）与 {@code taughtCount}。</p>
 */
@Data
public class KpVO {

    private Long id;
    private String name;
    private Integer sortOrder;

    /** 已标注的在用题数。 */
    private long problemCount;

    /** 其中基础题 / 提高题。 */
    private long basicCount;
    private long advCount;

    /** 有 student_kp 行的学生数（删除影响面提示）。 */
    private long studentStateCount;

    /** 已勾选讲授的班级数（删除影响面提示）。 */
    private long taughtCount;

    /** 直接前置知识点 id / 名称（仅 withPrereq=true 时填充）。 */
    private List<Long> prereqKpIds = new ArrayList<>();
    private List<String> prereqNames = new ArrayList<>();
}
