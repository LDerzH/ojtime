package com.ojtime.web.aimaker.dto;

import lombok.Data;

import java.time.OffsetDateTime;

/** AI 造题会话视图（列表项）（173）。 */
@Data
public class AiMakerSessionVO {

    private Long id;

    private Long userId;

    private String username;

    private String title;

    /** active | closed */
    private String status;

    /** 建成题目的内部 id */
    private Long problemId;

    /** 建成题号 */
    private String problemPid;

    /** 是否"AI 正在处理中"（最后一条消息是用户发的、且会话未关闭）——用于列表/头部显示"造题中"标记。 */
    private Boolean pendingReply;

    private OffsetDateTime createdAt;

    private OffsetDateTime updatedAt;
}
