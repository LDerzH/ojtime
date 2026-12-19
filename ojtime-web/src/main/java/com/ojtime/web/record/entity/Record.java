package com.ojtime.web.record.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 提交记录。字段与 03-数据库设计.sql 保持一致。
 *
 * <p>status 枚举：WAITING / COMPILING / JUDGING / AC / WA / TLE / MLE / RE / CE / SE。</p>
 */
@Data
@TableName("record")
public class Record {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long problemId;

    private Long contestId;

    private Long userId;

    /** 语言标识：cpp / python / java */
    private String language;

    /** C++ 编译标准（如 c++17）；非 C++ 或未指定为 null。见 schema-stage27-record-compiler.sql */
    private String std;

    /** C++ 是否开启 -O2；非 C++ 或未指定为 null */
    private Boolean optimize;

    /** 源码在 storage 的路径（相对 storage root） */
    private String codePath;

    /** 源码是否从「代码草稿」恢复：0=原始提交源码，1=草稿恢复（可能与提交时不一致） */
    private Integer codeRestored;

    private String status;

    private Integer score;

    /** 所有测试点中最大耗时，毫秒 */
    private Integer timeMs;

    /** 所有测试点中最大内存，KB */
    private Integer memoryKb;

    /** 编译错误信息（CE 时非空） */
    private String compilerMsg;

    private OffsetDateTime createdAt;

    private OffsetDateTime judgedAt;

    /** 测评实际加载的数据包版本。旧评测和无数据包的题型留空。 */
    private Integer dataVersion;

    /**
     * 抢单时刻（claim 时写 now()；判完保留便于排查）。
     *
     * <p>用于运行期「判题超时回收」：JUDGING 且 judging_at 超过阈值即视为卡死。
     * 见 schema-stage35-judging-timeout.sql。</p>
     */
    private OffsetDateTime judgingAt;

    @com.baomidou.mybatisplus.annotation.TableField(exist = false)
    private String judgeAttempt;

    /** 累计重测次数（单条/整题重测都会 +1），见 schema-stage30-rejudge-log.sql */
    private Integer rejudgeCount;

    /** 最近一次重测时间 */
    private OffsetDateTime lastRejudgeAt;

    /**
     * 各子任务得分汇总（JSON 数组文本，阶段66）。NULL / 空 = 未配置子任务（或旧记录）。
     * 示例：[{"id":"A","score":30,"maxScore":30,"eligible":true}, ...]
     */
    private String subtaskResults;

    /** 是否已取消成绩（作废）：不计入榜单/统计，记录保留、可恢复。 */
    private Boolean canceled;

    private OffsetDateTime canceledAt;

    private Long canceledBy;

    /** 取消成绩时暂存的原值（恢复时还原） */
    private String origStatus;
    private Integer origScore;
    private Integer origTimeMs;
    private Integer origMemoryKb;

    /**
     * 比赛模式提交标记：true 表示该提交来自备赛状态学生，
     * 判题时需将测试数据重命名为 <pid>.in / <pid>.out 以匹配 freopen。
     */
    @TableField("contest_mode")
    private Boolean contestMode;

    /**
     * 提交创建时该生该题已用过的最高帮助等级（none/hint/ai/solution），写入后不改。
     * 第一步恒为 none；个性化学习规划状态机以 AC && none 判定「自己做出」。
     */
    private String aidLevelAtSubmit;
}
