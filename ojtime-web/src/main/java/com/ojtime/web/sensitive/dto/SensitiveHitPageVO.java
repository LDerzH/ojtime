package com.ojtime.web.sensitive.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/** 敏感词命中日志分页结果。 */
@Data
public class SensitiveHitPageVO {

    private long total;

    private long page;

    private long size;

    private List<SensitiveHitLogVO> items = new ArrayList<>();
}
