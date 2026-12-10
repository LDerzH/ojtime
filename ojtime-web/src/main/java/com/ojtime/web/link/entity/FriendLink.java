package com.ojtime.web.link.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 友情链接。字段与 schema-stage28-friend-link.sql 保持一致。
 *
 * <p>公开接口只返回 enabled=true 的记录，按 sort asc、id asc 排序；
 * 后台（{@code link.manage}）可见全部并增删改。</p>
 */
@Data
@TableName("friend_link")
public class FriendLink {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 站点名称，最长 128 字符 */
    private String name;

    /** 站点地址，最长 512 字符 */
    private String url;

    /** 简介，可空，最长 255 字符 */
    private String description;

    /** 排序权重（越小越靠前，默认 0） */
    private Integer sort;

    /** 是否启用（false=隐藏，公开接口不返回） */
    private Boolean enabled;

    private OffsetDateTime createdAt;
}
