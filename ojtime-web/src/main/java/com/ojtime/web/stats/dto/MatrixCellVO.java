package com.ojtime.web.stats.dto;

import lombok.Data;

/**
 * 训练矩阵单格（对外）。
 *
 * <p>{@code solved=true} → 已 AC（绿）；{@code solved=false && attempts>0} → 尝试未 AC（黄）；
 * 无该键 → 未做（灰）。</p>
 */
@Data
public class MatrixCellVO {

    private boolean solved;

    private int attempts;

    public MatrixCellVO() {
    }

    public MatrixCellVO(boolean solved, int attempts) {
        this.solved = solved;
        this.attempts = attempts;
    }
}
