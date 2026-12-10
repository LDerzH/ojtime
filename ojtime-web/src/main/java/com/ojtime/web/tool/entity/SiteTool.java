package com.ojtime.web.tool.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 站点工具（首页右侧栏「工具」卡片）。
 *
 * <p>由管理员在「系统管理 → 工具管理」维护；公开接口只返回 enabled=true。</p>
 */
@Data
@TableName("site_tool")
public class SiteTool {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 完整名称（悬停 / 管理列表展示） */
    private String name;

    /** 短名称（首页两列网格展示，可空则回退到 name） */
    private String shortName;

    private String url;

    private String description;

    /** 排序权重（越小越靠前） */
    private Integer sort;

    private Boolean enabled;

    private OffsetDateTime createdAt;

    private OffsetDateTime updatedAt;
}
