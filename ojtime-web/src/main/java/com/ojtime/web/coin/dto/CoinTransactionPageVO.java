package com.ojtime.web.coin.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 哇点流水分页响应结构。
 */
@Data
public class CoinTransactionPageVO {

    private long total;

    private long page;

    private long size;

    private List<CoinTransactionVO> items = new ArrayList<>();
}
