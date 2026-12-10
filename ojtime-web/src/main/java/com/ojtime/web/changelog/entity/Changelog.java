package com.ojtime.web.changelog.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;
import java.time.OffsetDateTime;

/**
 * 更新日志（changelog）：记录每次版本改动的版本号、日期、要点、备注。
 *
 * <p>items 用 text 存 markdown 列表（多条要点用换行分隔），前端用 markdown 渲染，
 * 实现简单且灵活。排序按 released_at DESC、id DESC。</p>
 *
 * <p>权限：列表登录可见；增删改仅限管理员（system.changelog）。</p>
 */
@Data
@TableName("changelog")
public class Changelog {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 版本号，如 1.0.1 */
    private String version;

    /** 发布日期 */
    private LocalDate releasedAt;

    /** 改动要点（markdown 列表，多条用换行） */
    private String items;

    /** 可选备注/标题（≤255） */
    private String note;

    /** 创建人 user id */
    private Long createdBy;

    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;
}
