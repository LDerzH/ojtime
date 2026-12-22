package com.ojtime.web.file.dto;

import lombok.Data;

/**
 * 图床文件「被引用」出处（137 · {@code GET /api/admin/files/{id}/refs}）。
 *
 * <p>方案 A（实时反查，不建引用表）：扫内容表正文找 {@code /api/files/{id}}。</p>
 */
@Data
public class FileRefVO {

    /** 引用类型：DISCUSSION / ANNOUNCEMENT / SOLUTION / PROBLEM / AVATAR / BANNER */
    private String type;

    /** 记录 id：讨论/公告/题解/题目内部 id、用户 id、横幅 id */
    private Long id;

    /** 标题（题目/公告/帖子标题；头像为用户名） */
    private String title;

    /** 前端路由（可直接 router.push） */
    private String url;

    /** 作者/归属用户名（无则 null） */
    private String authorName;
    private Long authorId;

    /** 补充说明（仅「回复」来源时 = 「回复」；其余 null） */
    private String via;
}
