package com.ojtime.web.message.mute.dto;

import lombok.Data;

/** 批量禁言 / 解封中被跳过的目标（阶段「禁言页改全用户列表」）。 */
@Data
public class MuteSkipVO {

    /** 被跳过的用户 users.id */
    private Long uid;

    /** 跳过原因（已禁言 / 不能禁言管理员 / 未处于禁言中 …） */
    private String reason;
}
