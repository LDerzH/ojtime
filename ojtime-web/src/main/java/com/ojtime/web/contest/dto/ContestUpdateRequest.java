package com.ojtime.web.contest.dto;

import lombok.Data;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 更新比赛/作业请求体。字段可选，仅更新传入的非 null 字段。
 */
@Data
public class ContestUpdateRequest {

    /** 可见范围四档（多校区改造 P3b）：clazz / campus / school / public */
    private String audience;

    private String title;

    /** 比赛说明 / 详情正文（Markdown，阶段177） */
    private String content;

    private String kind;

    private String rule;

    private OffsetDateTime beginAt;

    private OffsetDateTime endAt;

    private OffsetDateTime lockAt;

    /** 封榜开关：false 表示关闭封榜（清空 lockAt）；true 时按 lockAt / lockMinutesBeforeEnd 启用 */
    private Boolean freezeEnabled;

    /** 相对封榜：比赛结束前 N 分钟开始封榜（与 lockAt 二选一，优先） */
    private Integer lockMinutesBeforeEnd;

    private Boolean isPublic;

    private Boolean allowRegister;

    private Boolean problemPublic;

    /** 比赛期间隐藏题目（阶段181） */
    private Boolean hideProblems;

    /** 比赛结束后允许补交（阶段191）；传入则更新，null 不改。 */
    private Boolean allowLateSubmit;

    /** 是否开启竞赛模式；null 不改。 */
    private Boolean arenaEnabled;

    /** 比赛/作业内是否允许在线 Studio C++ 断点调试；null 不改。 */
    private Boolean studioEnabled;

    /** 是否开启防切屏全屏监控；null 不改。 */
    private Boolean screenSwitchMonitor;

    /** 防切屏异常标红阈值（次，0~100）；null 不改。 */
    private Integer screenSwitchLimit;

    /** 是否允许复制粘贴；null 不改。 */
    private Boolean allowCopyPaste;

    /** 允许提交的编程语言（逗号分隔；传空串清除限制）；null 不改。 */
    private String allowedLanguages;

    /** 比赛进行中是否开放榜单；null 不改。 */
    private Boolean showRanking;

    /** 班级范围参与：指定班级 id（兼容单值） */
    private Long clazzId;

    /** 关联班级 id 列表（多班；传入则全量覆盖；与 clazzId 合并去重）。 */
    private List<Long> clazzIds;

    /** 作业布置方式：class（默认）或 students，发布后固定。 */
    private String homeworkAudience;

    /** 是否计入天梯（Elo 积分）；传入则更新。 */
    private Boolean ladderEnabled;

    /** 横幅图片 URL；传入则更新（传空字符串表示清除 → 使用默认样式）。 */
    private String bannerUrl;

    /** 首页轮播专用横幅 URL（传空串清除，清除后首页沿用 bannerUrl） */
    private String homeBannerUrl;

    /** 若传入则全量覆盖题目列表（格式同创建） */
    private List<ContestCreateRequest.ProblemItem> problems;
}
