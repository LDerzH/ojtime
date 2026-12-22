package com.ojtime.web.record.dto;

import lombok.Data;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 提交记录详情 VO（总状态 + 逐点明细）。
 */
@Data
public class RecordDetailVO {

    private Long id;

    private Long problemId;

    private Long contestId;

    private Long userId;

    /** 提交人用户名（阶段182） */
    private String username;

    /** 提交人真实姓名（阶段182；按隐私规则可能为 null，前端回退 username） */
    private String realname;

    private String problemPid;

    /** 题目标题（关联 problem 补齐；题目不存在/已删时为空） */
    private String problemTitle;

    private String language;

    /** C++ 编译标准（如 c++17）；非 C++ 或未指定为 null（阶段161，供详情页详细展示语言） */
    private String std;

    /** C++ 是否开启 -O2；非 C++ 或未指定为 null（阶段161） */
    private Boolean optimize;

    /** 题目难度（1-10）；题目不存在或已删时为 null（阶段168） */
    private Integer difficulty;

    private String status;

    private Integer score;

    private Integer timeMs;

    private Integer memoryKb;

    private String compilerMsg;

    /** 提交的源码 / 答案文本；无权限或文件缺失时为 null */
    private String code;

    /** 源码是否从「代码草稿」恢复：true 表示展示的代码可能与当时提交的版本不一致 */
    private Boolean codeRestored;

    private OffsetDateTime createdAt;

    private OffsetDateTime judgedAt;

    /** 测评实际加载的数据包版本。旧评测和无数据包的题型留空。 */
    private Integer dataVersion;

    /** 累计重测次数（单条/整题重测都会 +1）；>0 时前端展示「已重测 N 次」 */
    private Integer rejudgeCount;

    /** 是否已取消成绩（作废） */
    private Boolean canceled;

    private Boolean aiCanceled;
    private boolean canManageScore;

    private OffsetDateTime canceledAt;

    /** 最近一次重测时间（无重测时为 null） */
    private OffsetDateTime lastRejudgeAt;

    private List<RecordCaseVO> cases = new ArrayList<>();

    /**
     * 子任务得分汇总（阶段66）；为空表示本题未配置子任务（或旧记录）。
     * 非空时「得分」列应理解为 Σ 各已计分子任务得分。
     */
    private List<SubtaskResultVO> subtaskResults = new ArrayList<>();

    /** 是否为比赛模式提交（备赛状态） */
    private Boolean contestMode;

    /**
     * 是否盲测屏蔽中（OI 赛制比赛未结束，且查看者非 staff）。
     *
     * <p>true 时 status/score/timeMs/memoryKb/compilerMsg/judgedAt/cases 已置空，
     * 前端应展示「比赛进行中，评测结果暂不可见」。</p>
     */
    private Boolean blind;
}
