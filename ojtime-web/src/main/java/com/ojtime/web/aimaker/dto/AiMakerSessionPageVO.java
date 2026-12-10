package com.ojtime.web.aimaker.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/** AI 造题会话分页（173）。 */
@Data
public class AiMakerSessionPageVO {

    private long total;

    private long page;

    private long size;

    private List<AiMakerSessionVO> items = new ArrayList<>();
}
