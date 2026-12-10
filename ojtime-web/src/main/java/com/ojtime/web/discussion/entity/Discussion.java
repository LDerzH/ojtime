package com.ojtime.web.discussion.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 讨论帖。字段与 schema-stage17-discussion.sql 保持一致。
 *
 * <p>全站讨论区的帖子主体：title/content（markdown）、category（分类）、
 * problem_id（可空，关联题目内部 id，用于题目维度讨论）、
 * contest_id（可空，关联比赛内部 id，用于比赛维度讨论）、author_id、
 * pinned（置顶）/ featured（精华）/ locked（锁定，禁止回复）、views（浏览量）、
 * deleted（软删）。</p>
 *
 * <p>分类（阶段19，2 字分类 + 3 分组）：
 * 公告与反馈 notice/bug、学习交流 help/algo/review/share、自由讨论 chat。</p>
 *
 * <p>绑定规则（阶段19）：review 必绑 contest_id；help 可选 problem_id；
 * notice/bug/algo/share/chat 不绑定。</p>
 */
@Data
@TableName("discussion")
public class Discussion {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 标题，最长 255 字符 */
    private String title;

    /** 正文（markdown） */
    private String content;

    /** 分类：notice / bug / help / algo / review / share / chat */
    private String category;

    /** 关联题目内部 id（可空，problem.id） */
    private Long problemId;

    /** 关联比赛内部 id（可空，contest.id） */
    private Long contestId;

    /** 作者 users.id */
    private Long authorId;

    /** 是否置顶 */
    private Boolean pinned;

    /** 是否精华 */
    private Boolean featured;

    /** 是否锁定（禁止回复） */
    private Boolean locked;

    /** 浏览量 */
    private Integer views;

    /** 是否软删除 */
    private Boolean deleted;

    private OffsetDateTime createdAt;

    private OffsetDateTime updatedAt;
}
