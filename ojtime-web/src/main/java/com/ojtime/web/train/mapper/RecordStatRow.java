package com.ojtime.web.train.mapper;

import lombok.Data;

/** 逐题提交统计行（{@link TrainQueryMapper#selectRecordStats}）。 */
@Data
public class RecordStatRow {
    private Long problemId;
    private Long attempts;
    private Boolean solved;
    private Integer acTimeMs;
}
