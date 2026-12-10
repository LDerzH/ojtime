package com.ojtime.web.plan.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/** 按难度批量重算标档结果。 */
@Data
public class DifficultyConvertVO {

    private boolean dryRun;
    private int threshold;

    /** 扫描到的已标注题数。 */
    private int scanned;
    /** 需要变更档位的题数。 */
    private int changed;
    /** 实际写入条数（dryRun=0）。 */
    private int updated;
    /** difficulty 为 NULL 被跳过（按拍板口径不转换）。 */
    private int skippedNull;
    /** 已标注但题目已软删被跳过。 */
    private int skippedDeleted;

    /** 变更明细（dryRun 时供教练确认）。 */
    private List<Row> rows = new ArrayList<>();

    @Data
    public static class Row {
        private Long problemId;
        private Long kpId;
        private String pid;
        private String title;
        private Integer difficulty;
        private String fromLevel;
        private String toLevel;
    }
}
