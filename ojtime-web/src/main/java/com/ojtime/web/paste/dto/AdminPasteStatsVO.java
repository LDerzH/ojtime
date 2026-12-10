package com.ojtime.web.paste.dto;

import lombok.Data;

/** 云剪贴板后台统计概览（157）。 */
@Data
public class AdminPasteStatsVO {

    /** 总数。 */
    private long total;

    /** 公开条目数。 */
    private long publicCount;

    /** 私有条目数。 */
    private long privateCount;

    /** 今日新增数。 */
    private long todayCount;

    /** 总占用字节数（内容合计，UTF-8）。 */
    private long totalBytes;
}
