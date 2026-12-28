package com.ojtime.web.contest.dto;

import lombok.Data;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 比赛/作业详情 VO（含题目列表、参与者信息、当前用户参与状态）。
 */
@Data
public class ContestDetailVO {

    private Boolean canViewRanking;

    private Long id;

    private String title;

    /** 比赛说明 / 详情正文（Markdown，阶段177） */
    private String content;

    private String kind;

    private String homeworkAudience;

    private String rule;

    private OffsetDateTime beginAt;

    private OffsetDateTime endAt;

    private OffsetDateTime lockAt;

    private Boolean isPublic;
    private String audience;

    private Boolean allowRegister;

    private Boolean problemPublic;

    /** 比赛结束后隐藏题目（阶段181） */
    private Boolean hideProblems;

    /** 比赛结束后是否允许补交（阶段191，默认 true；补交不计入比赛成绩） */
    private Boolean allowLateSubmit;

    /** 是否开启竞赛模式。 */
    private Boolean arenaEnabled;

    /** 比赛/作业内是否允许在线 Studio C++ 断点调试。 */
    private Boolean studioEnabled;

    /** 是否开启防切屏全屏监控。 */
    private Boolean screenSwitchMonitor;

    /** 防切屏异常标红阈值（次；0 表示仅记录不标红）。 */
    private Integer screenSwitchLimit;

    /** 是否允许比赛期间复制粘贴。 */
    private Boolean allowCopyPaste;

    /** 允许提交的编程语言（逗号分隔；空表示不限制）。 */
    private String allowedLanguages;

    /** 比赛进行中是否开放榜单。 */
    private Boolean showRanking;

    /** 服务端当前时间（用于前端校准本地时钟漂移）。 */
    private OffsetDateTime serverTime;

    private Long ownerId;

    private String ownerUsername;

    /** 班级范围参与：指定班级 id */
    private Long clazzId;

    /** 兼容：单班名（多班时为第一个 / 逗号拼接前的值）。 */
    private String clazzName;

    /** 关联班级 id 列表（多班）。 */
    private java.util.List<Long> clazzIds;

    /** 关联班级名列表（与 clazzIds 对应）。 */
    private java.util.List<String> clazzNames;

    private String status;

    private Integer participantCount;

    /** 当前用户是否已参与（报名/被指定/公开赛自动参与） */
    private Boolean participated;

    /** 是否计入天梯（Elo 积分） */
    private Boolean ladderEnabled;

    /** 横幅图片 URL（可空，空则前端自动生成默认样式横幅） */
    private String bannerUrl;

    /** 首页轮播专用横幅 URL（可空） */
    private String homeBannerUrl;

    /** 所属校区 id（多校区 R8：前端判定 contest.edit.any 是否在本校区） */
    private Long campusId;

    private List<ContestProblemVO> problems = new ArrayList<>();
}
