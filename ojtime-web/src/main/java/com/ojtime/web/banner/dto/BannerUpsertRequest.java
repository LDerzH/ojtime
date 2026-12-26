package com.ojtime.web.banner.dto;

import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 新建 / 更新横幅请求体。
 *
 * <p>创建时 {@code title / imageUrl} 必填；更新时字段全可选，仅更新非 null 字段。</p>
 */
@Data
public class BannerUpsertRequest {

    /** 标题（≤128 字符） */
    /** 校区 id（可选；NULL = 全校可见） */
    private Long campusId;
    private Boolean schoolWide;

    private String title;

    /** 图片地址（≤512 字符） */
    private String imageUrl;

    /** 跳转地址（≤512 字符），可空 */
    private String linkUrl;

    /** 排序权重（≥0），缺省 0 */
    private Integer sort;

    /** 是否启用，缺省 true */
    private Boolean enabled;

    /**
     * 上线时间（可空），ISO-8601（如 {@code 2026-09-24T02:00:00Z}）。
     * 为空表示不限开始（立即生效）。
     */
    private OffsetDateTime startAt;

    /**
     * 下线时间（可空），ISO-8601（如 {@code 2026-09-24T02:00:00Z}）。
     * 为空表示不限结束（永久生效）。
     */
    private OffsetDateTime endAt;
}
