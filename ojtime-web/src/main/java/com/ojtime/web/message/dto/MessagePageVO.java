package com.ojtime.web.message.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/** 与某人的消息分页（GET /api/messages/with/{userId}）；items 按时间升序。 */
@Data
public class MessagePageVO {

    private long total;

    private long page;

    private long size;

    private List<MessageVO> items = new ArrayList<>();
}
