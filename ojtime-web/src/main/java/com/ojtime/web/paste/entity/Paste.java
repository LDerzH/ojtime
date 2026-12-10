package com.ojtime.web.paste.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 云剪贴板（仿洛谷 Luogu Paste）。
 *
 * <p>每条记录通过随机短码 {@link #shortId} 生成形如 {@code /paste/{shortId}} 的链接：
 * 公开（{@code public}）条目任何人拿到链接即可访问；私有（{@code private}）条目仅作者本人可读。</p>
 */
@Data
@TableName("paste")
public class Paste {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** URL 短码（8~10 位随机串，全局唯一） */
    private String shortId;

    /** 作者 user id */
    private Long userId;

    /** 标题（可空，≤200 字） */
    private String title;

    /** 内容（Markdown 原文） */
    private String content;

    /** 可见性：private | public */
    private String visibility;

    private OffsetDateTime createdAt;

    private OffsetDateTime updatedAt;
}
