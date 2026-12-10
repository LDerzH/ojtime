package com.ojtime.web.stats.dto;

import lombok.Data;

/**
 * 训练矩阵单格投影（内部用，来自一条 join 聚合查询）。
 */
@Data
public class MatrixCellRow {

    private Long userId;

    private Long problemId;

    /** 该学生在该题上是否已有 AC（true=已 AC）。 */
    private Boolean solved;

    /** 该学生在该题上的提交次数（所有状态）。 */
    private Long attempts;
}
