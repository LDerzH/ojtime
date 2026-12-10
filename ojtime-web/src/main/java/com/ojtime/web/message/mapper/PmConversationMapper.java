package com.ojtime.web.message.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.ojtime.web.message.dto.ConversationVO;
import com.ojtime.web.message.entity.PmConversation;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 会话 Mapper。
 *
 * <p>会话列表用<b>一条 SQL</b> 聚合（成员校验 + 最后消息 LATERAL + 未读数 LATERAL +
 * 成员数子查询），杜绝 N+1。列名 → 属性名依赖全局 map-underscore-to-camel-case。</p>
 */
@Mapper
public interface PmConversationMapper extends BaseMapper<PmConversation> {

    /** 按两个用户找已存在的单聊会话（幂等 find-or-create 用）。 */
    @Select("""
            SELECT c.*
            FROM pm_conversation c
            JOIN pm_conversation_member m1 ON m1.conversation_id = c.id AND m1.user_id = #{a}
            JOIN pm_conversation_member m2 ON m2.conversation_id = c.id AND m2.user_id = #{b}
            WHERE c.type = 'direct' AND c.deleted = false
            LIMIT 1
            """)
    PmConversation selectDirectByPair(@Param("a") Long a, @Param("b") Long b);

    /**
     * 我的会话列表（单聊 + 群聊混排，按最后消息时间倒序）。
     *
     * <p>未读口径：direct 用 {@code pm_message.read_at}；group 用成员
     * {@code last_read_at} 与消息 created_at 比较。待审消息（review_status<>'approved'）
     * 对非发送者不可见，也不计未读。</p>
     */
    @Select("""
            SELECT c.id                                                        AS id,
                   c.type                                                      AS type,
                   c.title                                                     AS title,
                   c.owner_id                                                  AS owner_id,
                   c.last_message_at                                           AS last_message_at,
                   (SELECT count(*) FROM pm_conversation_member cm
                     WHERE cm.conversation_id = c.id)                          AS member_count,
                   lm.content                                                  AS last_content,
                   lm.from_id                                                  AS last_from_id,
                   lm.created_at                                               AS last_at,
                   ou.id                                                       AS other_user_id,
                   ou.username                                                 AS other_username,
                   ou.realname                                                 AS other_realname,
                   COALESCE(un.cnt, 0)                                         AS unread
            FROM pm_conversation_member mem
            JOIN pm_conversation c ON c.id = mem.conversation_id AND c.deleted = false
            LEFT JOIN LATERAL (
                SELECT id,
                       CASE WHEN content = '' AND file_name IS NOT NULL
                            THEN '[文件] ' || file_name ELSE content END AS content,
                       from_id, created_at
                FROM pm_message
                WHERE conversation_id = c.id AND deleted_at IS NULL
                  AND (review_status = 'approved' OR from_id = #{me})
                ORDER BY id DESC
                LIMIT 1
            ) lm ON true
            LEFT JOIN LATERAL (
                -- 仅单聊需要“对端用户”；群聊该字段恒为 NULL，避免前端误把群成员当聊天对象
                SELECT user_id
                FROM pm_conversation_member
                WHERE c.type = 'direct'
                  AND conversation_id = c.id AND user_id <> #{me}
                LIMIT 1
            ) om ON true
            LEFT JOIN users ou ON ou.id = om.user_id
            LEFT JOIN LATERAL (
                SELECT count(*) AS cnt
                FROM pm_message m
                WHERE m.conversation_id = c.id
                  AND m.deleted_at IS NULL
                  AND m.review_status = 'approved'
                  AND m.from_id <> #{me}
                  AND (
                        (c.type = 'group'
                         AND m.created_at > COALESCE(mem.last_read_at, '-infinity'::timestamptz))
                     OR (c.type = 'direct'
                         AND m.to_id = #{me} AND m.read_at IS NULL)
                  )
            ) un ON true
            WHERE mem.user_id = #{me}
            ORDER BY COALESCE(c.last_message_at, lm.created_at) DESC NULLS LAST, c.id DESC
            """)
    List<ConversationVO> selectConversations(@Param("me") Long me);

    /** 群聊未读总数（导航红点，单聊未读仍走 MessageMapper 旧口径）。 */
    @Select("""
            SELECT count(*)
            FROM pm_message m
            JOIN pm_conversation c ON c.id = m.conversation_id
            JOIN pm_conversation_member mem ON mem.conversation_id = c.id AND mem.user_id = #{me}
            WHERE c.type = 'group'
              AND c.deleted = false
              AND m.deleted_at IS NULL
              AND m.review_status = 'approved'
              AND m.from_id <> #{me}
              AND m.created_at > COALESCE(mem.last_read_at, '-infinity'::timestamptz)
            """)
    long countGroupUnread(@Param("me") Long me);
}
