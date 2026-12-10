package com.ojtime.web.monitor.dto;

import lombok.Data;

/**
 * 在线用户条目（管理员「在线名单」）。
 *
 * <p>来源：{@code users.last_active_at}（最近活跃），见 {@code MonitorService.onlineUsers()}。
 * 仅管理员接口 {@code GET /api/admin/monitor/online-users} 返回，含真名。</p>
 */
@Data
public class OnlineUserVO {

    /** 用户 id。 */
    private Long id;

    /** 用户名。 */
    private String username;

    /** 真实姓名（管理员可见；未设置时为 null）。 */
    private String realname;

    /** 最近活跃时间（ISO-8601）。 */
    private String lastActiveAt;
}
