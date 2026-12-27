package com.ojtime.web.profile.dto;

import lombok.Data;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 个人主页（{@code GET /api/users/{id}/profile}）。
 *
 * <p><b>仅公开资料</b>：不含邮箱、密码哈希、登录时间等隐私字段。需登录访问。</p>
 */
@Data
public class UserProfileVO {

    private Long id;

    private String username;

    private String realname;

    /** 年级（可空） */
    private String grade;

    private String school;

    /** 文化课班级（行政班，自由文本，≤32 字；可空）。 */
    private String cultureClass;

    /** 个性签名（151，≤140 字；可空，公开展示） */
    private String signature;

    /** 头像访问地址（135）：如 {@code /api/files/12}；未设置时为 null（前端回退首字）。 */
    private String avatarUrl;

    /** 角色提示：学生 / 教师 / 管理员 */
    private String permissionLevelHint;

    private OffsetDateTime createdAt;

    private UserProfileStatsVO stats;

    /** 该用户获得的全部徽章（佩戴中的排前面） */
    private List<ProfileBadgeVO> badges = new ArrayList<>();

    /** 其中佩戴中的（供名字旁 / 顶部展示） */
    private List<ProfileBadgeVO> displayedBadges = new ArrayList<>();

    /** 该用户发布的题解总数（147；不含软删，与题解列表口径一致） */
    private Integer solutionCount = 0;

    /** 最近 5 条题解摘要（147，「TA 的题解」区块） */
    private List<SolutionSummaryVO> recentSolutions = new ArrayList<>();

    /** 用户选择是否公开提交记录。 */
    private Boolean recordsPublic;

    /** 当前访问者是否可查看提交及提交活动。 */
    private boolean canViewRecords;

    private ProblemActivityVO problemActivity;
}
