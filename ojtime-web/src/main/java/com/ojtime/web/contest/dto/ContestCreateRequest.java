package com.ojtime.web.contest.dto;

import lombok.Data;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 创建比赛/作业请求体。
 *
 * <p>problems 里每个 item 通过 problemId 定位题目，
 * score 为该题分值（默认 100），displayOrder 可省略（按数组顺序自动赋值）。</p>
 */
@Data
public class ContestCreateRequest {

    private String title;

    /** 比赛说明 / 详情正文（Markdown，可选，阶段177） */
    private String content;

    /** contest / homework，默认 contest */
    private String kind = "contest";

    /** ACM / OI，默认 ACM */
    private String rule = "ACM";

    private OffsetDateTime beginAt;

    private OffsetDateTime endAt;

    private OffsetDateTime lockAt;

    /** 封榜开关：false 表示不封榜（忽略 lockAt / lockMinutesBeforeEnd）；true/缺省时按 lockAt 或相对分钟数启用 */
    private Boolean freezeEnabled;

    /** 相对封榜：比赛结束前 N 分钟开始封榜（与 lockAt 二选一，优先）；需同时提供 endAt */
    private Integer lockMinutesBeforeEnd;

    /** 是否公开，默认 true */
    private Boolean isPublic = true;

    /** 是否开放自主报名，默认 false */
    private Boolean allowRegister = false;

    /** 题目是否对外公开，默认 false */
    private Boolean problemPublic = false;

    /** 比赛期间隐藏题目（学生），默认 true（阶段181） */
    private Boolean hideProblems = true;

    /** 班级范围参与：指定班级 id（可选，设置后该班成员可参与）。保留兼容；推荐用 clazzIds。 */
    private Long clazzId;

    /** 关联班级 id 列表（多班；与 clazzId 合并去重）。 */
    private List<Long> clazzIds;

    /** 作业布置方式：class（默认）或 students，发布后固定。 */
    private String homeworkAudience;

    /** 可见范围四档（多校区改造 P3b）：clazz / campus / school / public；不传按默认规则推导 */
    private String audience;

    /** 按学生布置时指定的用户 ID。 */
    private List<Long> participantIds;

    /** 是否计入天梯（Elo 积分）；缺省或 true 计入，false 不计入。 */
    private Boolean ladderEnabled = true;

    /** 比赛结束后允许补交（阶段191）：默认 true；补交成绩不计入比赛成绩。 */
    private Boolean allowLateSubmit = true;

    /** 是否开启竞赛模式（Arena 工作区及监考/调试子选项总开关，默认 false）。 */
    private Boolean arenaEnabled = false;

    /** 比赛/作业内是否允许在线 Studio C++ 断点调试（默认 false）。 */
    private Boolean studioEnabled = false;

    /** 是否开启防切屏全屏监控（默认 false）。 */
    private Boolean screenSwitchMonitor = false;

    /** 防切屏异常标红阈值（次；0 表示仅记录不标红；默认 3）。 */
    private Integer screenSwitchLimit = 3;

    /** 是否允许比赛期间复制粘贴（默认 true）。 */
    private Boolean allowCopyPaste = true;

    /** 允许提交的编程语言（逗号分隔，如 cpp,python；空表示不限制）。 */
    private String allowedLanguages;

    /** 比赛进行中是否开放榜单（默认 true）。 */
    private Boolean showRanking = true;

    /** 横幅图片 URL（可空，空则前端自动生成默认样式横幅） */
    private String bannerUrl;

    /** 首页轮播专用横幅 URL（可空；空则首页沿用 bannerUrl） */
    private String homeBannerUrl;

    private List<ProblemItem> problems = new ArrayList<>();

    /**
     * 单个挂载题目。
     */
    @Data
    public static class ProblemItem {

        /** 题目内部 id */
        private Long problemId;

        /** 该题分值，默认 100 */
        private Integer score = 100;

        /** 展示顺序（可省略，按数组顺序） */
        private Integer displayOrder;
    }
}
