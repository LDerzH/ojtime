package com.ojtime.web.admin.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 批量操作统一结果 VO（阶段100「便于网站管理」· 批量操作统一入口）。
 *
 * <p>风格参照 {@link BatchRolesResultVO}：给出请求数 / 成功数 / 失败数，
 * 失败项带原因明细。批量接口采用「逐条独立事务」语义（部分成功），
 * 故单条失败不会回滚已成功的条目。</p>
 */
@Data
public class BatchResultVO {

    /** 请求（去重后）的目标数。 */
    private int requested;

    /** 成功数。 */
    private int success;

    /** 失败数。 */
    private int failed;

    /** 成功的目标 id 列表（去重、保序）。 */
    private List<Long> succeededIds = new ArrayList<>();

    /** 失败明细（目标 id + 原因）。 */
    private List<BatchItemVO> failures = new ArrayList<>();

    /** 记一条成功。 */
    public void addSuccess(Long id) {
        success++;
        succeededIds.add(id);
    }

    /** 记一条失败。 */
    public void addFailure(Long id, String reason) {
        failed++;
        BatchItemVO item = new BatchItemVO();
        item.setId(id);
        item.setReason(reason);
        failures.add(item);
    }
}
