package com.ojtime.web.ranking.dto;

import lombok.Data;

/**
 * 榜单内部投影（Mapper 直出，再由 Service 组装成 {@link RankingEntryVO}）。
 */
@Data
public class RankingRow {

    private Long userId;

    private String username;

    private String realname;

    /** 榜单数值：AC 题数 / 近 7 天 AC 题数 / 累计哇点 */
    private Long value;
}
