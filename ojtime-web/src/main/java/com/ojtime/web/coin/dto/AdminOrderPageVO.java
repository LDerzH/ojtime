package com.ojtime.web.coin.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 管理端商城订单分页响应结构（阶段13 补全）。
 */
@Data
public class AdminOrderPageVO {

    private long total;

    private long page;

    private long size;

    private List<AdminOrderVO> items = new ArrayList<>();
}
