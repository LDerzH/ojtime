package com.ojtime.web.admin.dto;

import lombok.Data;

/**
 * 管理员「单个添加用户」请求体（阶段38）。
 *
 * <p>字段规则与公开注册完全一致（复用 {@link com.ojtime.web.auth.AccountValidator}）：</p>
 * <ul>
 *   <li>{@code username} —— 必填（3~32 位字母 / 数字 / 下划线）；</li>
 *   <li>{@code email} —— 必填（格式 + 全站唯一，大小写不敏感）；</li>
 *   <li>{@code password} —— 选填（留空 → 默认密码 {@code 123456}）；</li>
 *   <li>{@code realname} / {@code grade} / {@code clazz} —— 选填。</li>
 * </ul>
 *
 * <p><b>阶段50</b>：{@code grade} / {@code clazz} 需能匹配到年级字典 / 教学班；
 * {@code realname} 非空且 {@code grade} 匹配 → 视为已实名（realname_status=2）并挂「通过」角色；
 * 否则视为未实名（realname_status=0）挂「未实名组」角色；匹配不上的 grade/clazz 被忽略。</p>
 *
 * <p>与「注册」的区别只在<b>入口 / 权限</b>：本接口需 {@code user.manage}（管理员建号），
 * 注册为公开自助。</p>
 */
@Data
public class AdminUserCreateRequest {

    /** 用户名（必填，3~32 位字母 / 数字 / 下划线）。 */
    private String username;

    /** 邮箱（必填，全站唯一，大小写不敏感）。 */
    private String email;

    /** 密码（选填；留空 → 默认密码 123456）。 */
    private String password;

    /** 真实姓名（选填）。 */
    private String realname;

    /** 年级（选填，需匹配年级字典；匹配不上被忽略）。 */
    private String grade;

    private Long campusId;

    /** 班级（选填，需匹配已有教学班；匹配不上被忽略）。 */
    private String clazz;

    /** 文化课班级（选填，行政班自由文本，≤32 字）。 */
    private String cultureClass;
}
