package com.ojtime.web.rating.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.ojtime.web.rating.dto.FirstAcDifficultyRow;
import com.ojtime.web.rating.dto.MuteEventRow;
import com.ojtime.web.rating.dto.RatingEventRow;
import com.ojtime.web.rating.dto.RatingRow;
import com.ojtime.web.rating.dto.UserIdCountRow;
import com.ojtime.web.rating.dto.ViolationEventRow;
import com.ojtime.web.rating.entity.OjRating;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

/**
 * OJ 积分 Mapper。
 *
 * <p>口径：仅统计 {@code record.status=AC} 且题目未软删的提交；「首次 AC」按
 * {@code min(record.created_at)} 去重，硬窗口 {@code windowDays} 天。</p>
 */
@Mapper
public interface OjRatingMapper extends BaseMapper<OjRating> {

    /** 清空快照表（全量重算前调用）。 */
    @Update("DELETE FROM oj_rating")
    int clearAll();

    /** 「用户 × 难度」窗口内首次 AC 去重计数。 */
    @Select("""
            SELECT fa.user_id   AS user_id,
                   p.difficulty AS difficulty,
                   count(*)     AS cnt
            FROM (
                SELECT user_id, problem_id, min(created_at) AS first_at
                FROM record
                WHERE status = 'AC'
                GROUP BY user_id, problem_id
            ) fa
            JOIN problem p ON p.id = fa.problem_id AND p.deleted = false
            WHERE fa.first_at >= now() - make_interval(days => #{windowDays})
            GROUP BY fa.user_id, p.difficulty
            """)
    List<FirstAcDifficultyRow> firstAcByDifficulty(@Param("windowDays") int windowDays);

    /** 近窗口有 AC 的天数（行为分数据源）。 */
    @Select("""
            SELECT user_id AS user_id,
                   count(DISTINCT (created_at)::date) AS cnt
            FROM record
            WHERE status = 'AC'
              AND created_at >= now() - make_interval(days => #{windowDays})
            GROUP BY user_id
            """)
    List<UserIdCountRow> activeDays(@Param("windowDays") int windowDays);

    /** 天梯 rating（比赛分数据源）。key: user_id / rating */
    @Select("SELECT user_id, rating FROM user_rating")
    List<java.util.Map<String, Object>> allRatings();

    /** 敏感词命中事件（文本 / 图片）。 */
    @Select("""
            <script>
            SELECT user_id, source, created_at, id AS event_id, scope FROM sensitive_hit_log
            WHERE user_id IS NOT NULL
            <if test="userId != null">AND user_id = #{userId}</if>
            </script>
            """)
    List<ViolationEventRow> sensitiveHits(@Param("userId") Long userId);

    /** 禁言事件。 */
    @Select("""
            <script>
            SELECT user_id, muted_at, id AS event_id, scope FROM user_mute
            <if test="userId != null">WHERE user_id = #{userId}</if>
            </script>
            """)
    List<MuteEventRow> mutes(@Param("userId") Long userId);

    /** 举报成立（resolved）→ 归属到被举报内容作者。 */
    @Select("""
            <script>
            SELECT d.author_id AS user_id, r.created_at, r.target_id, r.target_type,
                   d.id AS discussion_id, d.title AS discussion_title
            FROM report r
            JOIN discussion d ON r.target_type = 'discussion' AND d.id = r.target_id
            WHERE r.status = 'resolved'
            <if test="userId != null">AND d.author_id = #{userId}</if>
            UNION ALL
            SELECT dr.author_id AS user_id, r.created_at, r.target_id, r.target_type,
                   dr.discussion_id, d.title AS discussion_title
            FROM report r
            JOIN discussion_reply dr ON r.target_type = 'reply' AND dr.id = r.target_id
            LEFT JOIN discussion d ON d.id = dr.discussion_id
            WHERE r.status = 'resolved'
            <if test="userId != null">AND dr.author_id = #{userId}</if>
            </script>
            """)
    List<RatingEventRow> resolvedReports(@Param("userId") Long userId);

    /** 积分榜（可选班内筛选）。total_score&gt;0 才上榜；并列按窗口题数降序、uid 升序稳定。 */
    @Select("""
            <script>
            SELECT u.id                   AS user_id,
                   u.username             AS username,
                   u.realname             AS realname,
                   r.total_score          AS total_score,
                   r.display_value        AS display_value,
                   r.window_problem_count AS window_problem_count,
                   r.percentile           AS percentile,
                   r.tier_key             AS tier_key
            FROM oj_rating r
            JOIN users u ON u.id = r.user_id
            <if test="clazzId != null">
            JOIN (SELECT DISTINCT cm.user_id FROM clazz_member cm
                  WHERE cm.clazz_id = #{clazzId}
                    AND cm.user_id NOT IN (
                      SELECT DISTINCT ur.user_id FROM user_role ur
                      JOIN role r ON r.id = ur.role_id
                      WHERE jsonb_exists_any(r.permissions::jsonb, array['identity.teacher','identity.admin'])
                    )) cm
                 ON cm.user_id = u.id
            </if>
            WHERE r.total_score &gt; 0
              AND (
                -- 非 staff 用户始终上榜；staff 仅当 show_in_ranking=true 时上榜（阶段206）
                u.id NOT IN (
                  SELECT DISTINCT ur.user_id FROM user_role ur
                  JOIN role r ON r.id = ur.role_id
                  WHERE jsonb_exists_any(r.permissions::jsonb, array['identity.teacher','identity.admin'])
                )
                OR u.show_in_ranking = true
              )
            ORDER BY r.total_score DESC, r.window_problem_count DESC, r.user_id ASC
            LIMIT #{limit} OFFSET #{offset}
            </script>
            """)
    List<RatingRow> topRating(@Param("limit") int limit, @Param("offset") int offset, @Param("clazzId") Long clazzId);

    /** 单用户全站名次 = 排在我前面的人数 + 1。无快照行时返回 null。 */
    @Select("""
            SELECT CASE WHEN (SELECT count(*) FROM oj_rating WHERE user_id = #{userId}) = 0 THEN NULL
                        ELSE count(*) + 1 END
            FROM oj_rating o
            WHERE o.total_score &gt; (SELECT total_score FROM oj_rating WHERE user_id = #{userId})
               OR (o.total_score = (SELECT total_score FROM oj_rating WHERE user_id = #{userId})
                   AND o.window_problem_count &gt; (SELECT window_problem_count FROM oj_rating WHERE user_id = #{userId}))
               OR (o.total_score = (SELECT total_score FROM oj_rating WHERE user_id = #{userId})
                   AND o.window_problem_count = (SELECT window_problem_count FROM oj_rating WHERE user_id = #{userId})
                   AND o.user_id &lt; #{userId})
            """)
    Long rankOf(@Param("userId") Long userId);
}
