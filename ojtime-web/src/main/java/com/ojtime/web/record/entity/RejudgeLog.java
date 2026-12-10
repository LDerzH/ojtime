package com.ojtime.web.record.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 重测日志（留痕）。任何形式的「重测」（单条提交 / 整题）都写一条，
 * 可追溯「谁在什么时候重测了哪道题 / 哪条提交、影响多少条记录」。
 *
 * <p>字段与 schema-stage30-rejudge-log.sql 保持一致。</p>
 */
@Data
@TableName("rejudge_log")
public class RejudgeLog {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 重测范围：record=单条提交 / problem=整题全部提交 */
    private String scope;

    /** 单条时为 record_id；整题时为 problem_id */
    private Long targetId;

    /** 关联题目 id（单条重测也会填，便于按题检索） */
    private Long problemId;

    /** 本次实际重置的记录数 */
    private Integer recordCount;

    /** 本次跳过的记录数（如判题中 JUDGING 的记录） */
    private Integer skippedCount;

    /** 操作者 user_id */
    private Long operatorId;

    /** 操作者用户名（冗余存，便于展示） */
    private String operatorName;

    private OffsetDateTime createdAt;
}
