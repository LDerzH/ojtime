package com.ojtime.web.ai.mapper;

import com.ojtime.web.ai.dto.AdminAiConversationVO;
import com.ojtime.web.ai.dto.AdminAiUserVO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 管理端 AI 对话管理 Mapper（阶段163）。
 *
 * <p>用显式 SQL 聚合「以用户为主视角」的用量统计；列一律用蛇形别名，靠
 * {@code map-underscore-to-camel-case} 映射到 VO。</p>
 */
@Mapper
public interface AdminAiMapper {

    /** 用过 AI（有消息）且匹配关键词的用户数。 */
    @Select("""
            <script>
            SELECT count(*) FROM (
                SELECT m.user_id
                FROM ai_message m
                JOIN users u ON u.id = m.user_id
                <where>
                    <if test="kw != null and kw != ''">
                        (u.username ILIKE '%' || #{kw} || '%' OR u.realname ILIKE '%' || #{kw} || '%')
                    </if>
                </where>
                GROUP BY m.user_id
            ) t
            </script>
            """)
    long countUsers(@Param("kw") String kw);

    /** 用过 AI 的用户分页（按最后使用时间倒序）。 */
    @Select("""
            <script>
            SELECT m.user_id AS user_id,
                   u.username AS username,
                   u.realname AS realname,
                   (SELECT count(*) FROM ai_conversation c
                     WHERE c.user_id = m.user_id AND c.deleted = false) AS conversation_count,
                   count(*) AS message_count,
                   count(*) FILTER (WHERE m.role = 'user'
                       AND m.created_at >= date_trunc('day', now())) AS today_count,
                   max(m.created_at) AS last_used_at
            FROM ai_message m
            JOIN users u ON u.id = m.user_id
            <where>
                <if test="kw != null and kw != ''">
                    (u.username ILIKE '%' || #{kw} || '%' OR u.realname ILIKE '%' || #{kw} || '%')
                </if>
            </where>
            GROUP BY m.user_id, u.username, u.realname
            ORDER BY max(m.created_at) DESC
            LIMIT #{limit} OFFSET #{offset}
            </script>
            """)
    List<AdminAiUserVO> pageUsers(@Param("kw") String kw,
                                  @Param("limit") long limit,
                                  @Param("offset") long offset);

    /** 某用户未删会话数。 */
    @Select("""
            SELECT count(*)
            FROM ai_conversation c
            WHERE c.user_id = #{userId} AND c.deleted = false
            """)
    long countUserConversations(@Param("userId") Long userId);

    /** 某用户未删会话分页（按更新时间倒序）。 */
    @Select("""
            SELECT c.id AS id,
                   c.title AS title,
                   c.problem_id AS problem_id,
                   (SELECT count(*) FROM ai_message m WHERE m.conversation_id = c.id) AS message_count,
                   c.created_at AS created_at,
                   c.updated_at AS updated_at
            FROM ai_conversation c
            WHERE c.user_id = #{userId} AND c.deleted = false
            ORDER BY c.updated_at DESC, c.id DESC
            LIMIT #{limit} OFFSET #{offset}
            """)
    List<AdminAiConversationVO> pageUserConversations(@Param("userId") Long userId,
                                                      @Param("limit") long limit,
                                                      @Param("offset") long offset);

    /** 用过 AI 的用户总数。 */
    @Select("SELECT count(DISTINCT user_id) FROM ai_message")
    long countTotalUsers();

    /** 未删会话总数。 */
    @Select("SELECT count(*) FROM ai_conversation WHERE deleted = false")
    long countTotalConversations();

    /** 今日提问总数（role=user）。 */
    @Select("SELECT count(*) FROM ai_message WHERE role = 'user' AND created_at >= date_trunc('day', now())")
    long countTodayUserMessages();
}
