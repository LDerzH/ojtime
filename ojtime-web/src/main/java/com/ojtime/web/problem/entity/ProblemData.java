package com.ojtime.web.problem.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 题目测试数据包。字段与 03-数据库设计.sql 保持一致。
 */
@Data
@TableName("problem_data")
public class ProblemData {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long problemId;

    private Integer version;

    private Integer caseCount;

    /** checker 类型：diff / spj */
    private String checkerType;

    /** SPJ checker 在 storage 的路径（阶段2 暂为空） */
    private String spjPath;

    /**
     * 外部评分器（scorer）源码在 storage 的路径（scorer 类型题目使用）。
     * 对应 checker_type='scorer'，与 grader 配合使用：grader 负责运行选手代码产出输出，
     * scorer 负责根据 in/out/ans 计算得分。
     */
    private String scorerPath;

    /** 数据包目录（storage 相对路径），含 1.in/1.out ... */
    private String storagePath;

    /**
     * 显式设置的各测试点分数（JSON 整数数组文本，如 {@code "[33,33,34]"}）。
     * NULL / 空 = 未显式设置 → 判题时按 {@code problem.total_score} 默认规则分配。
     * 见 schema-stage62-percase-score.sql。
     */
    private String caseScores;

    /**
     * 子任务分组配置（JSON 数组文本，阶段66）。NULL / 空 = 未配置 → 判题按 {@code case_scores}
     * / {@code problem.total_score} 的默认「按测试点给分」逻辑。
     * 见 schema-stage66-subtasks.sql。
     */
    private String subtaskConfig;

    private OffsetDateTime createdAt;
}
