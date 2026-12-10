package com.ojtime.web.coin.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 批量发币结果（解析成功记录 + 错误提示）。
 */
@Data
public class BatchAdjustResultVO {

    private List<BatchAdjustRecordVO> records = new ArrayList<>();

    private List<String> messages = new ArrayList<>();
}
