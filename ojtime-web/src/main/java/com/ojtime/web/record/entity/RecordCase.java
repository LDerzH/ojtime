package com.ojtime.web.record.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/**
 * 提交的逐测试点明细。字段与 03-数据库设计.sql 保持一致。
 */
@Data
@TableName("record_case")
public class RecordCase {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long recordId;

    /** 测试点序号，从 1 开始 */
    private Integer caseIdx;

    private String status;

    /** 该测试点得分（AC 得 {@link #maxScore}，否则 0） */
    private Integer score;

    /** 该测试点满分（按题目总分分配或显式设置的每点分数），见 schema-stage62-percase-score.sql */
    private Integer maxScore;

    private Integer timeMs;

    private Integer memoryKb;

    /** 附加信息（RE 退出码、WA 摘要等） */
    private String message;

    /** 该测试点所属子任务 id（阶段66，未分组为 null），见 schema-stage66-subtasks.sql */
    private String subtaskId;
}
