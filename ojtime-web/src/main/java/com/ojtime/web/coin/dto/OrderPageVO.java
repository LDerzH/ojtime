package com.ojtime.web.coin.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 商城订单分页响应结构。
 */
@Data
public class OrderPageVO {

    private long total;

    private long page;

    private long size;

    private List<OrderVO> items = new ArrayList<>();
}
