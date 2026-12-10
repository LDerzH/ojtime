package com.ojtime.web.audit.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 审计日志分页 VO（标准分页结构）。
 */
@Data
public class AuditLogPageVO {

    private long total;

    private long page;

    private long size;

    private List<AuditLogVO> items = new ArrayList<>();
}
