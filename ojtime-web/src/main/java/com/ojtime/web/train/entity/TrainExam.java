package com.ojtime.web.train.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 阶段考试（表 train_exam）。
 *
 * <p>一份「考试草稿」：按学情生成的题目列表，教师预览改题后创建为站内比赛/作业；
 * 考后写复盘与下一阶段计划草稿；教师确认后才对训练计划生效。</p>
 */
@Data
@TableName("train_exam")
public class TrainExam {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 关联训练计划（可空：也可不带计划直接组一场阶段考试）。 */
    private Long planId;

    private Long ownerTeacherId;

    private String title;

    /** class | student */
    private String scope;

    private Long clazzId;

    private Long studentId;

    /** ai | rule */
    private String mode;

    /** draft | created | reviewed | archived */
    private String status;

    private Integer totalScore;

    private Integer durationMinutes;

    /** 难度配比（JSON：{"easy":40,"medium":40,"hard":20}）。 */
    private String difficultyRatio;

    /** 阶段课次（可选）。 */
    private Integer lessonSeq;

    /** 题目列表（JSON：[{problemId,score,displayOrder}]）。 */
    private String problems;

    /** 学情依据（JSON：薄弱知识点 + 卡点题）。 */
    private String weakPoints;

    /** 创建后的比赛/作业 id。 */
    private Long contestId;

    /** contest | homework */
    private String contestKind;

    /** 比赛赛制（ACM/OI/IOI/LEDO）。 */
    private String examRule;

    /** 生成时的提示（JSON 字符串数组：题量不足等）。 */
    private String suggestions;

    /** 题量不足时自动生成的建题 AI 提示词（可直接复制给造题 AI）。 */
    private String makerPrompt;

    /** 考后复盘（JSON：排名 / 得分分布 / 各题通过率 / 薄弱知识点）。 */
    private String review;

    /** 下一阶段计划草稿（JSON：summary + actions）。 */
    private String nextPlan;

    private Boolean nextPlanApplied;

    private OffsetDateTime createdAt;

    private OffsetDateTime updatedAt;
}
