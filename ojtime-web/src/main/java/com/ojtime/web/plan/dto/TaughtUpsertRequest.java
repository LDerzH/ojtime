package com.ojtime.web.plan.dto;

import lombok.Data;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 上课勾选请求（方案 §3.3 ⑦）。
 *
 * @param kpIds    本次课讲授的知识点 id 清单
 * @param replace  true=全量替换本班勾选（删除清单外的旧记录）；false=增量幂等 upsert（默认）
 * @param taughtAt 讲授时间，可空=服务端 now()
 */
@Data
public class TaughtUpsertRequest {

    private List<Long> kpIds;

    private Boolean replace;

    private OffsetDateTime taughtAt;
}
