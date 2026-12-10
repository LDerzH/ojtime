package com.ojtime.web.setting;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 系统设置键值对。
 *
 * <p>key 为点分字符串（如 {@code site.name}、{@code dashboard.title}），
 * 值以 TEXT 存储。白名单与默认值见 {@link SystemSettingService}。</p>
 */
@Data
@TableName("system_setting")
public class SystemSetting {

    /** 设置键（点分字符串，主键） */
    @TableId(value = "key", type = IdType.INPUT)
    private String key;

    /** 设置值（文本） */
    private String value;

    /** 最后更新时间 */
    private OffsetDateTime updatedAt;
}
