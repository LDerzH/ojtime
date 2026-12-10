package com.ojtime.web.codedraft.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 编程题代码草稿（跨设备）。每 {@code (user_id, problem_id, language)} 一条。
 *
 * <p>进入题目页优先读服务端草稿；编辑变化节流保存；提交成功后仍保留（下次进题带出上次提交的代码）。</p>
 */
@Data
@TableName("code_draft")
public class CodeDraft {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long userId;

    private Long problemId;

    /** 语言标识（cpp / python / java…） */
    private String language;

    /** 代码全文 */
    private String code;

    private OffsetDateTime updatedAt;
}
