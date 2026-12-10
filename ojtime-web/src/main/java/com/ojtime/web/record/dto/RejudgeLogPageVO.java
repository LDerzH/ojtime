package com.ojtime.web.record.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 重测日志分页 VO（标准分页结构）。
 */
@Data
public class RejudgeLogPageVO {

    private long total;

    private long page;

    private long size;

    private List<RejudgeLogVO> items = new ArrayList<>();
}
