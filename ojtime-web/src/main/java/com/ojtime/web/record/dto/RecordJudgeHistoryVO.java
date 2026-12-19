package com.ojtime.web.record.dto;

import lombok.Data;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 重测历史条目 VO（阶段161）。
 *
 * <p>对应 {@code record_judge_history} 一行；{@code cases} 由 {@code cases_json}
 * 反序列化而来（结构同 {@link RecordCaseVO}），用于还原存档时的逐点明细表。</p>
 */
@Data
public class RecordJudgeHistoryVO {

    private Long id;

    private Long recordId;

    /** 第几次重测「之前」的结果（= 存档时的 rejudge_count） */
    private Integer round;

    /** 存档时的总状态 */
    private String status;

    private Integer score;

    private Integer timeMs;

    private Integer memoryKb;

    /** 存档时的判题完成时间 */
    private OffsetDateTime judgedAt;

    /** 测评实际加载的数据包版本。旧评测和无数据包的题型留空。 */
    private Integer dataVersion;

    /** 存档写入时间 */
    private OffsetDateTime archivedAt;

    /** 重测操作者 id */
    private Long operatorId;

    /** 重测操作者用户名 */
    private String operatorName;

    /** 存档时的逐点明细（来自 cases_json；解析失败 / 为空时为空列表） */
    private List<RecordCaseVO> cases = new ArrayList<>();

    /**
     * 是否盲测屏蔽中（OI 赛制比赛未结束，且查看者非管理员）。
     *
     * <p>true 时 status/score/memoryKb/cases 已置空，前端应展示为「未知」。</p>
     */
    private Boolean blind;
}
