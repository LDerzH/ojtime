package com.ojtime.web.aimaker.dto;

import lombok.Data;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/** AI 造题会话消息视图（173）。 */
@Data
public class AiMakerMessageVO {

    private Long id;

    /** user | assistant | system */
    private String role;

    private String content;

    /** 附件文件 id 列表（仅对话参考，不入题库） */
    private List<Long> attachmentIds = new ArrayList<>();

    private OffsetDateTime createdAt;
}
