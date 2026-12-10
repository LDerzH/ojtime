package com.ojtime.web.changelog.dto;

import lombok.Data;

import java.time.LocalDate;

/**
 * 新建 / 更新更新日志请求体。
 *
 * <p>创建时 version / items 必填；更新时字段全可选，仅更新非 null 字段。</p>
 */
@Data
public class ChangelogUpsertRequest {

    /** 版本号（≤32 字符） */
    private String version;

    /** 发布日期，默认今天 */
    private LocalDate releasedAt;

    /** 改动要点（markdown 列表，多条用换行） */
    private String items;

    /** 备注/标题，可空（≤255 字符） */
    private String note;
}
