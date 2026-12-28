package com.ojtime.web.contest.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 比赛 / 作业。字段与 03-数据库设计.sql 对齐，并按阶段 7 需求扩展：
 * allow_register（开放自主报名）、problem_public（题目是否公开）、deleted（软删除）。
 *
 * <p>kind：contest（比赛）/ homework（作业）；rule：ACM（罚时）/ OI（总分封榜）/ IOI（总分实时）/ LEDO（乐多·CF 衰减）。</p>
 */
@Data
@TableName("contest")
public class Contest {

    public static final String HOMEWORK_BY_CLASS = "class";
    public static final String HOMEWORK_BY_STUDENTS = "students";

    @TableId(type = IdType.AUTO)
    private Long id;

    private String title;

    /** 比赛说明 / 详情正文（Markdown，阶段177） */
    private String content;

    /** contest / homework */
    private String kind;

    /** 为空时沿用旧作业或比赛的可见规则。 */
    private String homeworkAudience;

    public boolean isClassHomework() {
        return HOMEWORK_BY_CLASS.equals(homeworkAudience);
    }

    public boolean isStudentHomework() {
        return HOMEWORK_BY_STUDENTS.equals(homeworkAudience);
    }

    /** ACM / OI / IOI / LEDO（乐多） */
    private String rule;

    private OffsetDateTime beginAt;

    private OffsetDateTime endAt;

    /** 榜单封榜时间（暂仅存储，封榜冻结逻辑留 TODO） */
    private OffsetDateTime lockAt;

    /** 是否公开（公开：所有学生可见、可参与；私有：仅报名参与者可见） */
    private Boolean isPublic;

    /** 是否开放学生自主报名 */
    private Boolean allowRegister;

    /** 题目是否对外公开（true 时非参赛者也能看题面） */
    private Boolean problemPublic;

    /** 比赛期间隐藏题目（阶段181，默认 true）：开启时该比赛的题对学生从题库列表/搜索中隐藏，
     *  但仍可从比赛页进入题面；比赛结束后恢复题目原本可见性（临时覆盖，不改 problem.is_public）。 */
    private Boolean hideProblems;

    /** 班级范围参与：指定班级（阶段8 新增；与 is_public/participants 叠加，班级成员即参与者） */
    private Long clazzId;

    /** 是否计入天梯（Elo 积分）；默认 true。天梯结算时按此开关过滤（见 schema-ladder.sql）。 */
    @TableField("ladder_enabled")
    private Boolean ladderEnabled;

    /**
     * 比赛结束后是否允许补交（阶段191，默认 true）：
     * 开启时学生（已报名/参赛班成员）在 endAt 之后仍可提交该比赛的题，
     * 但成绩不计入比赛成绩 —— 仅在排名里以「赛内分/赛后分」表示（见 RankingService）。
     * 关闭时保持原行为：结束后一律拒绝提交（「比赛已结束」）。
     */
    private Boolean allowLateSubmit;

    /** 是否开启竞赛模式（Arena 沉浸式工作区及监考/调试子选项的总开关，默认 false）。 */
    @TableField("arena_enabled")
    private Boolean arenaEnabled;

    /** 比赛/作业内是否允许在线 Studio C++ 断点调试（默认 false，防切屏场景按场开启）。 */
    @TableField("studio_enabled")
    private Boolean studioEnabled;

    /** 是否开启防切屏全屏监控（默认 false）。 */
    @TableField("screen_switch_monitor")
    private Boolean screenSwitchMonitor;

    /** 防切屏异常标红阈值（次；0 表示仅记录不标红；默认 3）。 */
    @TableField("screen_switch_limit")
    private Integer screenSwitchLimit;

    /** 是否允许比赛期间在 IDE 内复制粘贴（默认 true）。 */
    @TableField("allow_copy_paste")
    private Boolean allowCopyPaste;

    /** 允许提交的编程语言（逗号分隔，如 cpp,python；null/空表示不限制）。 */
    @TableField("allowed_languages")
    private String allowedLanguages;

    /** 比赛进行中是否允许选手查看榜单（默认 true）。 */
    @TableField("show_ranking")
    private Boolean showRanking;

    private Long ownerId;

    /** 校区 id（多校区改造 P3）：创建人所属校区 */
    private Long campusId;

    /**
     * 可见范围四档（多校区改造 P3）：clazz=班级作业 / campus=本校区 / school=全校 / public=公开。
     * 历史数据由 V11 迁移回填。
     */
    private String audience;

    /** 横幅图片 URL（可空，空则前端自动生成默认样式横幅） */
    private String bannerUrl;

    /** 首页轮播专用横幅 URL（可空；空则首页沿用 bannerUrl） */
    private String homeBannerUrl;

    private Boolean deleted;

    private OffsetDateTime createdAt;

    private OffsetDateTime updatedAt;
}
