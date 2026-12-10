package com.ojtime.web.plan.dto;

import lombok.Data;

import java.util.List;

/**
 * 知识点新增 / 修改请求。
 *
 * <p>{@code prereqKpIds} 语义：{@code null} = 不修改现有前置；空数组 = 清空前置；
 * 非空 = 全量替换为该列表（同事务先删后插，插入前做全图环检测）。</p>
 */
@Data
public class KpUpsertRequest {

    private String name;

    /** 排序号，小在前；null 时新增取当前最大值 +10。 */
    private Integer sortOrder;

    /** 直接前置知识点 id 列表。 */
    private List<Long> prereqKpIds;
}
