package com.ojtime.web.message.mute.dto;

import lombok.Data;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 全用户列表行（{@code GET /api/admin/mute/users}，阶段「禁言页改全用户列表」）。
 *
 * <p>每行 = 一个站点用户 + 其<b>当前生效</b>禁言汇总（无生效则 muted=false）。</p>
 */
@Data
public class MuteUserRowVO {

    /** 用户 users.id */
    private Long userId;

    /** 用户名 */
    private String username;

    /** 真实姓名（可空） */
    private String realname;

    /** 账号状态：0 正常 1 禁用（透出，便于前台展示） */
    private Integer status;

    /** 是否处于禁言中（active 且未到期） */
    private boolean muted;

    /** 是否永久禁言（存在永久生效禁言） */
    private boolean permanent;

    /** 汇总到期时间：任一永久则 null；否则取最晚到期时间；未禁言为 null */
    private OffsetDateTime expiresAt;

    /** 当前生效禁言的范围并集（post / solution / record / pm） */
    private List<String> scope = new ArrayList<>();
}
