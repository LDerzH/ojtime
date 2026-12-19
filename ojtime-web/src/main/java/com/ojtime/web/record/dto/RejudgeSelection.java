package com.ojtime.web.record.dto;

import java.time.OffsetDateTime;

/** Null selects all versions, 0 selects untracked results. The end timestamp is exclusive. */
public record RejudgeSelection(Integer dataVersion, OffsetDateTime from, OffsetDateTime until, String previewToken) {
    public RejudgeSelection {
        if (dataVersion != null && dataVersion < 0) throw new IllegalArgumentException("数据版本无效");
        if (from != null && until != null && !from.isBefore(until)) throw new IllegalArgumentException("结束时间必须晚于开始时间");
    }
}
