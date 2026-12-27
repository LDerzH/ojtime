package com.ojtime.web.admin.dto;

import lombok.Data;

/**
 * 更新用户请求体（阶段25：实名 / 年级 / 状态；阶段96 增加班级 clazzId；阶段97 增加年级 gradeId。
 * 不改密码、不改权限）。
 *
 * <p>字段可选：仅更新传入的非 null 字段。</p>
 */
@Data
public class AdminUserUpdateRequest {

    private String realname;

    /** 文化课班级（行政班，自由文本，≤32 字；null=不改，空串=清空）。 */
    private String cultureClass;

    /**
     * 年级名（<b>兼容字段，已降级为兜底</b>；阶段97 起请优先用 {@link #gradeId}）。
     *
     * <p>仅在 {@link #gradeId} 为 null 时才据此解析：按名称匹配<b>启用中</b>的年级字典取 id，
     * 同时回写年级名与 {@code grade_id}；匹配不上则仅写年级名文本（旧行为）。</p>
     */
    private String grade;

    /**
     * 年级 id（阶段97；引用 {@code grade} 字典）。三态语义（对齐 {@code clazzId}）：
     * <ul>
     *   <li>{@code null}：不改年级；</li>
     *   <li>{@code 0}：清空年级（{@code grade_id} 与年级名文本均置空）；</li>
     *   <li>{@code >0}：设为该年级（须存在且启用），同步回写年级名文本 {@code users.grade}。</li>
     * </ul>
     * 与 {@link #grade} 同时传入时以本字段为准。
     */
    private Long gradeId;

    /** 0 正常 1 禁用 */
    private Integer status;

    /**
     * 班级 id（可选，阶段96）：
     * <ul>
     *   <li>{@code null}：不改班级；</li>
     *   <li>{@code 0}：清空班级（移出所有班）；</li>
     *   <li>{@code >0}：把学生改到该班（自动移出旧班，保证「学生唯一班」）。</li>
     * </ul>
     * 仅对学生生效；教师/管理员身份用户在名册改班会被拒绝。
     */
    private Long clazzId;

    /**
     * 校区 id（多校区 R7）：
     * <ul>
     *   <li>{@code null}：不改校区；</li>
     *   <li>{@code >0}：把该用户改到目标校区（须存在且启用；跨校区需校级权限
     *       {@code user.manage.school}，校区级管理员只能在本校区范围内调整）。</li>
     * </ul>
     * 改校区时年级 / 班级怎么处理由 {@link #clearPlacement} 决定。
     */
    private Long campusId;

    /**
     * 改校区时是否<b>同时清空</b>年级 / 班级（多校区 R7，可选）：
     * <ul>
     *   <li>{@code null} 或 {@code true}：清空（默认，避免年级 / 班级跨校区不一致）；</li>
     *   <li>{@code false}：保留原年级 / 班级（须仍属于目标校区，否则 400 报错）。</li>
     * </ul>
     * 仅在本次确实改了校区、且未显式传 {@code gradeId} / {@code clazzId} 时生效。
     */
    private Boolean clearPlacement;
}

