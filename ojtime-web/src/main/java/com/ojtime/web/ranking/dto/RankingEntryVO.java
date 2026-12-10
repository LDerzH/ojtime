package com.ojtime.web.ranking.dto;

import lombok.Data;

/**
 * 榜单行（对外）。
 */
@Data
public class RankingEntryVO {

    /** 名次（1 起；并列按 value desc, userId asc 从简，不跳号） */
    private int rank;

    private Long userId;

    private String username;

    private String realname;

    /** 榜单数值：AC 题数 / 近 7 天 AC 题数 / 累计哇点 */
    private Long value;
}
