package com.ojtime.web.record.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 重测历史快照（阶段161）。每条记录每次「重测之前」的旧评测结果在此留档一份，
 * 便于提交详情页翻看历次评测对比。
 *
 * <p>字段与 {@code schema-161-record-judge-history.sql} 保持一致。</p>
 *
 * <p>存档时机：在重测（单条 / 整题）清空逐点明细、重置状态 <b>之前</b>写入。
 * {@code round} 取存档时的 {@code record.rejudge_count}（即「第 N 次重测之前」）。
 * 无有效结果（WAITING / COMPILING / JUDGING）的记录不产生快照。</p>
 */
@Data
@TableName("record_judge_history")
public class RecordJudgeHistory {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 所属提交记录 id */
    private Long recordId;

    /** 第几次重测「之前」的结果（= 存档时的 record.rejudge_count） */
    private Integer round;

    /** 存档时的总状态（AC / WA / TLE / ... ） */
    private String status;

    /** 存档时的得分 */
    private Integer score;

    /** 存档时的最大用时（毫秒） */
    private Integer timeMs;

    /** 存档时的最大内存（KB） */
    private Integer memoryKb;

    /** 逐点明细快照 JSON（RecordCaseVO 列表），见 DTO 注释 */
    private String casesJson;

    /** 存档时的判题完成时间 */
    private OffsetDateTime judgedAt;

    /** 测评实际加载的数据包版本。旧评测和无数据包的题型留空。 */
    private Integer dataVersion;

    /** 存档写入时间 */
    private OffsetDateTime archivedAt;

    /** 操作者 user_id（重测人；可能为空） */
    private Long operatorId;

    /** 操作者用户名（冗余存，便于展示） */
    private String operatorName;
}
