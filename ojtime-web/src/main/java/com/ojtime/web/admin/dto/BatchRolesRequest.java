package com.ojtime.web.admin.dto;

import lombok.Data;

import java.util.List;

/**
 * 批量设置用户角色请求体（阶段42）。
 *
 * <p>body：{@code {"userIds":[1,2,3],"roleIds":[5,6],"mode":"append"}}。</p>
 *
 * <ul>
 *   <li>{@code append} —— <b>追加</b>：保留用户原有角色，额外挂上 {@code roleIds}（已存在的跳过）；</li>
 *   <li>{@code replace} —— <b>覆盖</b>：先清空该用户全部角色，再设为 {@code roleIds}
 *       （{@code roleIds} 为空数组 = 清空角色）。</li>
 * </ul>
 *
 * <p><b>站点所有者保护</b>：{@code is_owner=true}（LDerzH / admin）的用户一律跳过，不会改其角色。</p>
 */
@Data
public class BatchRolesRequest {

    /** 目标用户 id 列表（必填、非空；去重后处理）。 */
    private List<Long> userIds;

    /** 目标角色 id 列表（append 模式不可为空；replace 模式空数组 = 清空角色）。 */
    private List<Long> roleIds;

    /** 模式：{@code append}（追加）| {@code replace}（覆盖）。 */
    private String mode;
}
