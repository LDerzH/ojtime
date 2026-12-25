package com.ojtime.web.problem.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 题目。字段与 03-数据库设计.sql 保持一致。
 */
@Data
@TableName("problem")
public class Problem {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 展示编号，如 1000 */
    private String pid;

    private String title;

    private Integer difficulty;

    /** 时限毫秒 */
    private Integer timeMs;

    /** 内存限制 KB */
    private Integer memoryKb;

    /** 类型：normal / spj / interactive / objective / answer */
    private String type;

    /** 题目总分（默认 100）。按测试点给分时的总分来源，见 schema-stage62-percase-score.sql */
    private Integer totalScore;

    /** 题面 markdown */
    private String content;

    /** 客观题标准答案（JSON：题号 → [标准答案, 分值]），仅 type=objective 使用 */
    private String objectiveAnswers;

    private Long ownerId;

    /** 校区 id（多校区改造 P3）：出题人所属校区，创建时写入 */
    private Long campusId;

    private Boolean isPublic;

    private Boolean deleted;

    /** 防AI蜜罐变量名（空则用全局默认） */
    private String antiAiVar;

    private OffsetDateTime createdAt;

    private OffsetDateTime updatedAt;
}
