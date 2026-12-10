package com.ojtime.web.status.dto;

import lombok.Data;

/** 今日统计：提交数 / AC 数（按 Asia/Shanghai 自然日）。 */
@Data
public class TodayVO {

    /** 今日提交数 */
    private long submit;

    /** 今日 AC 数 */
    private long ac;

    public TodayVO() {
    }

    public TodayVO(long submit, long ac) {
        this.submit = submit;
        this.ac = ac;
    }
}
