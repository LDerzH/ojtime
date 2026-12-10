package com.ojtime.web.ai.dto;

import lombok.Data;

/** 对话中的一条消息（role: user / assistant）。 */
@Data
public class ChatMessage {

    private String role;

    private String content;
}
