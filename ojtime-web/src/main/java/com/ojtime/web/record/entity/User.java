package com.ojtime.web.record.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 用户（阶段2 仅用于记录归属，不做登录）。
 * 字段与 03-数据库设计.sql 保持一致（MVP 子集）。
 */
@Data
@TableName("users")
public class User {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String username;

    private String passwordHash;

    /** Hydro PBKDF2 密码盐（仅 hash_type='hydro' 的老账号使用；BCrypt 用户为 NULL） */
    private String passwordSalt;

    /** 密码哈希类型：'bcrypt'（默认）| 'hydro'（HydroOJ PBKDF2） */
    private String hashType;

    private String email;

    private String realname;

    /** 年级（阶段25：如「高一」「2026级」「初二」；可空） */
    private String grade;

    /**
     * 用户年级（阶段49）：引用 {@code grade.id}。<b>替代旧的文本字段 {@link #grade}（已停用）</b>；
     * 实名认证提交 / 审核通过时写入。
     */
    @TableField("grade_id")
    private Long gradeId;

    /** 校区 id（多校区改造 P1）：年级 / 教学班 / 用户的最外层归属 */
    private Long campusId;

    /**
     * 实名认证状态（阶段49）：0=未提交 1=待审核 2=已通过 3=已拒绝。
     * 见 {@link com.ojtime.web.realname.RealnameStatus}。
     */
    private Integer realnameStatus;

    /** 实名提交时间（阶段49） */
    private OffsetDateTime realnameSubmitAt;

    /** 实名审核人 user id（阶段49，可空） */
    private Long realnameReviewBy;

    /** 实名审核时间（阶段49） */
    private OffsetDateTime realnameReviewAt;

    /** 实名拒绝理由（阶段49，可空） */
    private String realnameRejectReason;

    private String school;

    /** 文化课班级（行政班，自由文本，≤32 字；可空） */
    @TableField("culture_class")
    private String cultureClass;

    /** 个性签名（151，≤140 字；trim 后为空 = 未设置，可空） */
    private String signature;

    /** 0=学生 10=教师 100=管理员 */
    private Integer permission;

    /**
     * 站点所有者（阶段32）：true 时权限恒为管理员全集，不受角色影响、不可被降权/删角色。
     * 由 {@code LDerzH} / {@code admin}（按 username）置位，见
     * {@link com.ojtime.web.auth.perm.OwnerRegistry}。
     */
    @TableField("is_owner")
    private Boolean isOwner;

    /**
     * 系统账号（阶段194）：true 时权限恒为管理员全集（与站点所有者同等，用于发系统类消息），
     * 但身份标识是「系统账号」而非「所有者」；同样不可被降权/删角色/禁用/重置密码/改名。
     * 由 {@code admin}（按 username）置位，见 {@link com.ojtime.web.auth.perm.OwnerRegistry}。
     */
    @TableField("is_system")
    private Boolean isSystem;

    /** 0 正常 1 禁用 */
    private Integer status;

    private OffsetDateTime lastLoginAt;

    /**
     * 最近活跃时间（「在线用户」统计改进）：已登录用户每次 API 请求由
     * {@link com.ojtime.web.auth.ActivityTracker} 上报（60 秒节流）。
     * 在线 = {@code last_active_at >= now() - 窗口}。可空（历史用户无记录）。
     */
    @TableField("last_active_at")
    private OffsetDateTime lastActiveAt;

    private OffsetDateTime createdAt;

    /** 哇点余额（阶段13；阶段54：改用 Long 防溢出） */
    private Long coinBalance;

    /** 累计获得哇点（只增不减，阶段13；阶段54：改用 Long 防溢出） */
    private Long coinTotal;

    /** 头像：引用 file_object.id（135；为空时前端回退显示用户名首字） */
    @TableField("avatar_file_id")
    private Long avatarFileId;

    /**
     * 头像审核（阶段207，被动审核）：非空 = 已被管理员下架，前端不再显示头像。
     * 上传后默认直接显示，管理员事后主动检查才发现问题。
     */
    @TableField("avatar_rejected_at")
    private OffsetDateTime avatarRejectedAt;

    /** 头像下架原因（管理员填写，可选） */
    @TableField("avatar_reject_reason")
    private String avatarRejectReason;

    /**
     * 修改用户名次数（145）：0 = 从未改过名（终身首次免费），之后每次扣哇点。
     * 管理员代改不增加此计数。
     */
    @TableField("rename_count")
    private Integer renameCount;

    /** 上次自行修改用户名的时间（145；冷却 7 天用；从未改过为 null） */
    @TableField("last_rename_at")
    private OffsetDateTime lastRenameAt;

    /**
     * 提交记录公开（172）：true=任何登录用户可查看该用户的全部提交记录（默认）；
     * false=仅本人 + 教师/管理员可查看。列为 {@code records_public}，默认 TRUE。
     */
    @TableField("records_public")
    private Boolean recordsPublic;

    /**
     * 比赛模式（备赛状态）：true 时该学生处于备赛状态，
     * 提交时必须按 NOI 规范上传文件夹且代码含 freopen，否则判 0。
     * 列为 {@code contest_mode}，默认 FALSE。
     */
    @TableField("contest_mode")
    private Boolean contestMode;

    /**
     * 是否在排行榜中显示（阶段206）：
     * 学生（非 staff）始终显示，该字段无意义；
     * 教师/管理员（staff）默认不显示（false），仅当设为 true 时才出现在排行榜。
     * 列为 {@code show_in_ranking}，默认 FALSE。
     */
    @TableField("show_in_ranking")
    private Boolean showInRanking;

    /**
     * 是否被标记为作弊者（AI 作弊自动标记）：true 时用户名全站显示为灰色。
     * 列为 {@code flagged_cheater}，默认 FALSE。
     */
    @TableField("flagged_cheater")
    private Boolean flaggedCheater;

    private java.time.OffsetDateTime cheaterUntil;

    public Boolean getFlaggedCheater() {
        return Boolean.TRUE.equals(flaggedCheater)
                && cheaterUntil != null && cheaterUntil.isAfter(java.time.OffsetDateTime.now());
    }
}
