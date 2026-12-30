package com.ojtime.web.message.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.ojtime.web.message.dto.ThreadVO;
import com.ojtime.web.message.dto.AdminPmMessageVO;
import com.ojtime.web.message.dto.AdminThreadVO;
import com.ojtime.web.message.dto.UserSearchVO;
import com.ojtime.web.message.entity.Message;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 私信 Mapper。
 *
 * <p>除基础 CRUD（MyBatis-Plus）外，提供两条 SQL 层聚合查询：
 * 会话列表（每个对端取最后一条 + 未读数，避免 N+1）与用户搜索。</p>
 *
 * <p>列名 → 属性名依赖全局 {@code map-underscore-to-camel-case} 配置。</p>
 */
@Mapper
public interface MessageMapper extends BaseMapper<Message> {

    /**
     * 我的会话列表：以对端用户为一行，取最后一条消息 + 该对端发来的未读数，
     * 按最后消息时间倒序。会话按无序对 (least(from,to), greatest(from,to)) 分组。
     */
    @Select("""
            WITH pair AS (
                SELECT CASE WHEN from_id = #{me} THEN to_id ELSE from_id END AS other_id,
                       CASE WHEN content = '' AND file_name IS NOT NULL
                            THEN '[文件] ' || file_name
                            ELSE content END AS content,
                       created_at, id, from_id
                FROM pm_message
                WHERE (from_id = #{me} OR to_id = #{me}) AND deleted_at IS NULL
                  AND (review_status = 'approved' OR from_id = #{me})
            ),
            last_msg AS (
                SELECT DISTINCT ON (other_id) other_id, content, created_at, from_id
                FROM pair
                ORDER BY other_id, created_at DESC, id DESC
            ),
            unread AS (
                SELECT from_id AS other_id, count(*) AS unread
                FROM pm_message
                WHERE to_id = #{me} AND read_at IS NULL AND deleted_at IS NULL
                  AND review_status = 'approved'
                GROUP BY from_id
            )
            SELECT l.other_id               AS other_user_id,
                   u.username               AS other_username,
                   u.realname               AS other_realname,
                   l.content                AS last_content,
                   l.created_at             AS last_at,
                   (l.from_id = #{me})      AS last_from_me,
                   COALESCE(un.unread, 0)   AS unread
            FROM last_msg l
            JOIN users u ON u.id = l.other_id
            LEFT JOIN unread un ON un.other_id = l.other_id
            ORDER BY l.created_at DESC
            """)
    List<ThreadVO> selectThreads(@Param("me") Long me);

    /**
     * 按用户名 / 真实姓名模糊搜索，或按用户 ID 精确匹配（登录用户即可），最多 20 条。
     *
     * <p><b>阶段175</b>：关键词为纯数字时，额外按 {@code users.id} 精确匹配（ID 唯一不重复）。</p>
     */
    @Select("""
            SELECT id, username, realname
            FROM users
            WHERE username ILIKE '%' || #{kw} || '%'
               OR COALESCE(realname, '') ILIKE '%' || #{kw} || '%'
               OR (#{kw} ~ '^[0-9]+$' AND id = CAST(#{kw} AS BIGINT))
            ORDER BY id
            LIMIT 20
            """)
    List<UserSearchVO> searchUsers(@Param("kw") String kw);

    /** 与班级名册的教师身份一致。仅无有效教学班时，按本校区负责人角色查找。 */
    @Select("""
            WITH my_classes AS (
                SELECT c.id FROM clazz_member m JOIN clazz c ON c.id = m.clazz_id
                WHERE m.user_id = #{senderId} AND c.deleted = false
            )
            SELECT u.id, u.username, u.realname
            FROM users u
            WHERE u.status = 0 AND u.is_system = false AND u.id <> #{senderId}
              AND (
                (EXISTS (SELECT 1 FROM my_classes c JOIN clazz_member m ON m.clazz_id = c.id
                         WHERE m.user_id = u.id)
                 AND EXISTS (SELECT 1 FROM user_role ur JOIN role r ON r.id = ur.role_id
                             WHERE ur.user_id = u.id AND jsonb_exists_any(r.permissions::jsonb,
                                 array['identity.teacher','identity.admin'])))
                OR
                (NOT EXISTS (SELECT 1 FROM my_classes)
                 AND u.campus_id = (SELECT campus_id FROM users WHERE id = #{senderId})
                 AND EXISTS (SELECT 1 FROM user_role ur JOIN role r ON r.id = ur.role_id
                             WHERE ur.user_id = u.id AND r.name = '校区负责人包'))
              )
            ORDER BY u.id
            """)
    List<UserSearchVO> selectStaff(@Param("senderId") Long senderId);

    // ------------------------------------------------------------------
    // 管理端（阶段99）：全部会话 / 任意两人对话 / 回收站
    // ------------------------------------------------------------------

    /** 管理端：全部会话（无序对聚合），可选按 userId 过滤其参与的会话；按最后消息时间倒序。 */
    @Select("""
            SELECT t.pair_a            AS pairA,
                   t.pair_b            AS pairB,
                   ua.username         AS aUsername,
                   ua.realname         AS aRealname,
                   ub.username         AS bUsername,
                   ub.realname         AS bRealname,
                   t.last_content      AS lastContent,
                   t.last_at           AS lastAt
            FROM (
                SELECT least(from_id, to_id) AS pair_a,
                       greatest(from_id, to_id) AS pair_b,
                       max(created_at) AS last_at,
                       (array_agg(content ORDER BY created_at DESC, id DESC))[1] AS last_content
                FROM pm_message
                WHERE deleted_at IS NULL
                  AND (CAST(#{userId} AS bigint) IS NULL OR from_id = CAST(#{userId} AS bigint) OR to_id = CAST(#{userId} AS bigint))
                GROUP BY pair_a, pair_b
            ) t
            JOIN users ua ON ua.id = t.pair_a
            JOIN users ub ON ub.id = t.pair_b
            ORDER BY t.last_at DESC
            LIMIT #{limit} OFFSET #{offset}
            """)
    List<AdminThreadVO> selectAllThreads(@Param("userId") Long userId,
                                         @Param("limit") long limit,
                                         @Param("offset") long offset);

    /** 管理端：会话总数（与 selectAllThreads 同口径）。 */
    @Select("""
            SELECT count(*) FROM (
                SELECT least(from_id, to_id) AS a, greatest(from_id, to_id) AS b
                FROM pm_message
                WHERE deleted_at IS NULL
                  AND (CAST(#{userId} AS bigint) IS NULL OR from_id = CAST(#{userId} AS bigint) OR to_id = CAST(#{userId} AS bigint))
                GROUP BY a, b
            ) x
            """)
    long countAllThreads(@Param("userId") Long userId);

    /** 管理端：任意两人对话（时间降序，最新在前）；includeDeleted=true 含已软删。 */
    @Select("""
            SELECT m.id          AS id,
                   m.from_id     AS fromId,
                   uf.username   AS fromUsername,
                   m.to_id       AS toId,
                   ut.username   AS toUsername,
                   m.content     AS content,
                   m.problem_id  AS problemId,
                   m.read_at     AS readAt,
                   m.created_at  AS createdAt,
                   m.deleted_at  AS deletedAt,
                   m.deleted_by  AS deletedBy
            FROM pm_message m
            JOIN users uf ON uf.id = m.from_id
            JOIN users ut ON ut.id = m.to_id
            WHERE ((m.from_id = #{a} AND m.to_id = #{b}) OR (m.from_id = #{b} AND m.to_id = #{a}))
              AND (m.deleted_at IS NULL OR CAST(#{includeDeleted} AS boolean))
            ORDER BY m.created_at DESC, m.id DESC
            LIMIT #{limit} OFFSET #{offset}
            """)
    List<AdminPmMessageVO> selectPairMessages(@Param("a") Long a,
                                              @Param("b") Long b,
                                              @Param("includeDeleted") boolean includeDeleted,
                                              @Param("limit") long limit,
                                              @Param("offset") long offset);

    /** 管理端：任意两人对话总数。 */
    @Select("""
            SELECT count(*)
            FROM pm_message m
            WHERE ((m.from_id = #{a} AND m.to_id = #{b}) OR (m.from_id = #{b} AND m.to_id = #{a}))
              AND (m.deleted_at IS NULL OR CAST(#{includeDeleted} AS boolean))
            """)
    long countPairMessages(@Param("a") Long a,
                           @Param("b") Long b,
                           @Param("includeDeleted") boolean includeDeleted);

    /** 管理端：回收站（仅已软删，按软删时间倒序）。 */
    @Select("""
            SELECT m.id          AS id,
                   m.from_id     AS fromId,
                   uf.username   AS fromUsername,
                   m.to_id       AS toId,
                   ut.username   AS toUsername,
                   m.content     AS content,
                   m.problem_id  AS problemId,
                   m.read_at     AS readAt,
                   m.created_at  AS createdAt,
                   m.deleted_at  AS deletedAt,
                   m.deleted_by  AS deletedBy
            FROM pm_message m
            JOIN users uf ON uf.id = m.from_id
            JOIN users ut ON ut.id = m.to_id
            WHERE m.deleted_at IS NOT NULL
            ORDER BY m.deleted_at DESC, m.id DESC
            LIMIT #{limit} OFFSET #{offset}
            """)
    List<AdminPmMessageVO> selectRecycle(@Param("limit") long limit,
                                         @Param("offset") long offset);

    /** 管理端：回收站总数。 */
    @Select("SELECT count(*) FROM pm_message WHERE deleted_at IS NOT NULL")
    long countRecycle();
}
