package com.ojtime.web.admin.dto;

import lombok.Data;

/**
 * 批量操作请求体（阶段100）。
 *
 * <p>统一承载批量目标 id 列表；不同接口取用其中相应字段。</p>
 */
@Data
public class BatchIdsRequest {

    /** 目标 id 列表（用户 id / 私信 id / 题目 id）。 */
    private java.util.List<Long> ids;

    /** 别名：部分接口前端习惯用 uids。 */
    private java.util.List<Long> uids;
}
