package com.ojtime.web.coin.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 全员哇点总览（管理用；需 coin.overview）。
 */
@Data
public class CoinOverviewVO {

    private long total;
    private long page;
    private long size;

    /** 全站哇点合计（当前余额之和）。 */
    private long balanceSum;

    private List<Row> items = new ArrayList<>();

    @Data
    public static class Row {
        private Long id;
        private String username;
        /** 真实姓名（按可见性裁剪：教师/管理员可见或对象是老师时返回，否则 null） */
        private String realname;
        /** 当前余额 */
        private Long balance;
        /** 累计获得 */
        private Long total;
    }
}
