package com.ojtime.web.aimaker.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/** AI 造题会话详情（含全部消息，按时间正序）（173）。 */
@Data
public class AiMakerSessionDetailVO {

    private AiMakerSessionVO session;

    /** 消息（正序：旧 → 新） */
    private List<AiMakerMessageVO> messages = new ArrayList<>();
}
