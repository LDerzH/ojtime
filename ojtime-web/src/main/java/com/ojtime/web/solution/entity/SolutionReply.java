package com.ojtime.web.solution.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 题解回复（楼层）。字段与 schema-solution-reply.sql 保持一致。
 *
 * <p>结构完全对齐讨论区 {@code discussion_reply}：支持 {@code parentId} 楼中楼。</p>
 */
@Data
@TableName("solution_reply")
public class SolutionReply {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 所属题解 solution.id */
    private Long solutionId;

    /** 回复正文（markdown） */
    private String content;

    /** 作者 users.id */
    private Long authorId;

    /** 被回复的回复 id（solution_reply.id），可空；为空表示回复主楼。 */
    private Long parentId;

    /** 是否软删除 */
    private Boolean deleted;

    private OffsetDateTime createdAt;
}
