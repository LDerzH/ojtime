package com.ojtime.web.solution.dto;

import lombok.Data;

/**
 * 待审题解数量（GET /api/solutions/pending-count）。
 */
@Data
public class SolutionPendingCountVO {

    /** 待审（status=pending）题解数量 */
    private long count;

    public SolutionPendingCountVO() {
    }

    public SolutionPendingCountVO(long count) {
        this.count = count;
    }
}
