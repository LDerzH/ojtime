package com.ojtime.web.status.dto;

import lombok.Data;

/** 评测队列：等待中 / 判题中条数。 */
@Data
public class QueueVO {

    /** WAITING 条数 */
    private long waiting;

    /** JUDGING 条数 */
    private long judging;

    public QueueVO() {
    }

    public QueueVO(long waiting, long judging) {
        this.waiting = waiting;
        this.judging = judging;
    }
}
