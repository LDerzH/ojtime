package com.ojtime.web.record.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 提交记录分页列表响应结构（「我的提交」）。
 */
@Data
public class RecordPageVO {

    private long total;

    private long page;

    private long size;

    private List<RecordListItemVO> items = new ArrayList<>();
}
