package com.ojtime.web.admin.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 批量设置角色结果（阶段42）。
 *
 * <p>幂等：某用户重复执行同一操作时 {@code added}/{@code removed} 为空，计入 {@code unchanged} 而非 {@code affected}。</p>
 */
@Data
public class BatchRolesResultVO {

    /** 本次使用的模式：append / replace。 */
    private String mode;

    /** 请求（去重后）的用户数。 */
    private int requested;

    /** 实际发生变更的用户数。 */
    private int affected;

    /** 无变化（幂等命中）的用户数。 */
    private int unchanged;

    /** 逐人生效明细（不含被跳过者）。 */
    private List<BatchRolesItemVO> details = new ArrayList<>();

    /** 被跳过的用户（站点所有者 / 用户不存在）。 */
    private List<BatchRolesSkipVO> skipped = new ArrayList<>();
}
