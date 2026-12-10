package com.ojtime.web.backup.dto;

import lombok.Data;

/**
 * 恢复请求体（阶段100·备份 / 恢复可视化）。
 *
 * <p>恢复为<b>危险操作</b>（会清空并重建现有库），除「仅站点所有者」外，
 * 还要求调用方显式回填站点名（{@code confirm}）作为二次确认。</p>
 */
@Data
public class RestoreRequest {

    /** 二次确认：须等于当前站点名（{@code site.name} 设置项，默认 {@code OJTime}）。 */
    private String confirm;
}
