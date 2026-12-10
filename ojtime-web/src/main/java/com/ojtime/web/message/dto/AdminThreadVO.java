package com.ojtime.web.message.dto;

import lombok.Data;

import java.time.OffsetDateTime;

/** 管理端「全部会话」一行（GET /api/admin/pm/threads）：无序对 + 双方用户名 + 最后一条。 */
@Data
public class AdminThreadVO {

    /** 对端 A（较小的 user id） */
    private Long pairA;

    /** 对端 B（较大的 user id） */
    private Long pairB;

    private String aUsername;

    private String aRealname;

    private String bUsername;

    private String bRealname;

    /** 该会话最后一条消息正文（未软删） */
    private String lastContent;

    private OffsetDateTime lastAt;
}
