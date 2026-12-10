package com.ojtime.web.sensitive.dto;

import lombok.Data;

/**
 * 敏感词词库规模统计（轻量概览，<b>不返回词条内容</b>）。
 *
 * <p>管理端「词库」Tab 默认只展示统计卡，不铺开词表。</p>
 */
@Data
public class SensitiveWordStatsVO {

    /** 词条总数 */
    private long total;

    /** 启用数 */
    private long enabled;

    /** 停用数 */
    private long disabled;

    /** level=1 提示档 */
    private long level1;

    /** level=2 拦截档 */
    private long level2;

    /** level=3 硬拦档 */
    private long level3;
}
