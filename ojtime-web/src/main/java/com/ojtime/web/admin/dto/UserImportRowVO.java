package com.ojtime.web.admin.dto;

import lombok.Data;

/**
 * 批量导入的「单行结果 / 单行提交」VO（阶段37）。
 *
 * <p>同时用于：① 预览时回显每行状态；② 前端确认导入时把预览通过的行原样回传。</p>
 */
@Data
public class UserImportRowVO {

    /** 物理行号（1 起，含表头；用于定位问题行）。 */
    private Integer row;

    private String username;

    private String realname;

    /** 邮箱（可选；填了才做格式 + 唯一校验，阶段36）。 */
    private String email;

    private String grade;

    /** 班级名称（选填，阶段50；匹配教学班用）。 */
    private String clazz;

    /** 文化课班级（选填，行政班自由文本，≤32 字）。 */
    private String cultureClass;

    /** 校区名称（选填，多校区改造 R6；匹配校区用）。 */
    private String campus;

    private String school;

    /**
     * 密码。
     * <p>预览时：CSV 填了则回显明文；留空则回显空串，前端提示「将用默认密码 123456」。</p>
     */
    private String password;

    /**
     * 身份档位（0=学生 10=教师 100=管理员）。
     *
     * @deprecated 阶段40 起不再识别 CSV 的 {@code permission} 列，导入用户一律为 0（学生）；
     *             本字段仅为兼容旧请求体保留，后端忽略其值。
     */
    @Deprecated
    private Integer permission;

    /**
     * 可选列 roles 的原始文本（多个角色名用 | 或 ; 分隔）。
     *
     * @deprecated 阶段40 起不再识别 CSV 的 {@code roles} 列，导入用户仅自动挂内置「学生」角色；
     *             本字段仅为兼容旧请求体保留，后端忽略其值。
     */
    @Deprecated
    private String roles;

    /**
     * 状态：{@code ok} 可导入 / {@code invalid} 非法 / {@code duplicate} 重复。
     */
    private String status;

    /** 不通过原因（status != ok 时有值）。 */
    private String reason;
}
