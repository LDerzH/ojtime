package com.ojtime.web.auth.dto;

import lombok.Data;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 用户信息 VO（不含密码等敏感字段）。
 */
@Data
public class UserInfoVO {

    private Long id;

    private String username;

    /** <b>兼容字段（已无语义）</b>：0=学生 10=教师 100=管理员。权限完全由 {@link #permissions} 决定。 */
    private Integer permission;

    /** 站点所有者（阶段32；阶段194 仅 LDerzH）：true 时权限恒为全量，不可被降权/删角色 */
    private Boolean isOwner;

    /** 系统账号（阶段194；admin）：权限仍恒为全量，但身份是「系统账号」而非「所有者」 */
    private Boolean isSystem;

    /** 当前用户具备的权限点列表（其全部角色的并集；无角色 → 空列表）。 */
    private List<String> permissions;

    /** 0=正常 1=禁用 */
    private Integer status;

    private String email;

    private String realname;

    /** 实名认证状态（阶段49）：0=未提交 1=待审核 2=已通过 3=已拒绝 */
    private Integer realnameStatus;

    /** 用户年级 id（阶段49，引用 grade；可空） */
    private Long gradeId;

    private Long campusId;

    private String school;

    /** 文化课班级（行政班，自由文本，≤32 字；可空）。 */
    private String cultureClass;

    /** 个性签名（151，≤140 字；可空） */
    private String signature;

    /** 头像访问地址（135）：如 {@code /api/files/12}；未设置时为 null（前端回退首字）。 */
    private String avatarUrl;
    private OffsetDateTime avatarRejectedAt;
    private String avatarRejectReason;

    /**
     * 修改用户名次数（145）：0 = 从未改过名。<br/>
     * {@code renameCount == 0} → 终身首次免费；之后每次扣 {@code renameCost} 哇点。
     */
    private Integer renameCount;

    /** 本次改名是否免费（145；{@code renameCount == 0}）。 */
    private Boolean renameFree;

    /** 当前「修改用户名」每次所需哇点（145；系统设置 {@code user.renameCoinCost}，0 = 免费）。 */
    private Integer renameCost;

    /** 改名冷却天数（145；固定 7）。 */
    private Integer renameCooldownDays;

    /** 下次可改名时间（145；从未改过 => null = 立即可改）。 */
    private OffsetDateTime nextRenameAt;

    /** 当前哇点余额（145；供改名弹窗显示）。 */
    private Long coinBalance;

    /** 提交记录是否公开（172）：true=任何人可看（默认），false=仅本人+教师/管理员。 */
    private Boolean recordsPublic;

    /**
     * 比赛模式（备赛状态）：true 时该学生处于备赛状态，
     * 提交时必须按 NOI 规范上传文件夹且代码含 freopen，否则判 0。
     */
    private Boolean contestMode;

    /**
     * 备赛编号：仅处于备赛状态时有值，格式 YHXXXX（如 YH0002）。
     * 用于提交目录结构与横幅提醒。
     */
    private String contestNo;

    /**
     * 是否在排行榜中显示（阶段206）：
     * 仅教师/管理员（staff）有意义——默认 false（不上榜），设为 true 时才显示在排行榜；
     * 学生始终显示，该字段无意义。
     */
    private Boolean showInRanking;
}
