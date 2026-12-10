package com.ojtime.web.audit.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 审计告警分页（阶段100）。
 */
@Data
public class AuditAlertPageVO {

    private long total;
    private long page;
    private long size;
    private List<AuditAlertVO> items = new ArrayList<>();
}
