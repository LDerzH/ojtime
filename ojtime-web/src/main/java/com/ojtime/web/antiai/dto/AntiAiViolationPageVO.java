package com.ojtime.web.antiai.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * AI 作弊违规记录分页 VO。
 */
@Data
public class AntiAiViolationPageVO {

    private long total;
    private long page;
    private long size;
    private List<AntiAiViolationVO> items = new ArrayList<>();
}
