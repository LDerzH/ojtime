package com.ojtime.web.message.dto;

import lombok.Data;

/** 未读数（GET /api/messages/unread-count）。 */
@Data
public class UnreadCountVO {

    private long count;

    public UnreadCountVO() {
    }

    public UnreadCountVO(long count) {
        this.count = count;
    }
}
