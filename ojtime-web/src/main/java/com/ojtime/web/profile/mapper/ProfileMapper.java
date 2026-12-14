package com.ojtime.web.profile.mapper;

import com.ojtime.web.profile.dto.ProblemActivityVO;
import com.ojtime.web.profile.dto.SolutionSummaryVO;
import com.ojtime.web.profile.dto.UserProfileStatsVO;
import com.ojtime.web.record.dto.RecordListItemVO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 个人页聚合查询 Mapper。
 *
 * <p>统计口径与 {@code StatsMapper}（进度看板）一致：均排除软删题目
 * （{@code problem.deleted = false}）。全部 SQL 层聚合，无 N+1。</p>
 */
@Mapper
public interface ProfileMapper {

    /**
     * 提交数 / 去重 AC 数（一条聚合查询）。列名 → 属性名依赖全局
     * {@code map-underscore-to-camel-case} 配置。
     */
    @Select("""
            SELECT count(*)                                              AS submit_count,
                   count(DISTINCT r.problem_id) FILTER (WHERE r.status = 'AC') AS ac_count
            FROM record r
            JOIN problem p ON p.id = r.problem_id AND p.deleted = false
            WHERE r.user_id = #{userId}
            """)
    UserProfileStatsVO statsOf(@Param("userId") Long userId);

    /**
     * 全局 AC 榜名次（1 起，与 {@code /api/ranking?type=ac} 同口径：value desc, userId asc，不跳号）。
     * 无 AC 记录 → 无行 → 返回 null。
     */
    @Select("""
            WITH ac AS (
                SELECT r.user_id, count(DISTINCT r.problem_id) AS cnt
                FROM record r
                JOIN problem p ON p.id = r.problem_id AND p.deleted = false
                WHERE r.status = 'AC'
                GROUP BY r.user_id
            )
            SELECT t.rn
            FROM (
                SELECT user_id,
                       row_number() OVER (ORDER BY cnt DESC, user_id ASC) AS rn
                FROM ac
            ) t
            WHERE t.user_id = #{userId}
            """)
    Long acRank(@Param("userId") Long userId);

    @Select("""
            SELECT (r.created_at AT TIME ZONE 'Asia/Shanghai')::date AS date,
                   COUNT(DISTINCT r.problem_id) AS problem_count
            FROM record r
            JOIN problem p ON p.id = r.problem_id AND p.deleted = false
            WHERE r.user_id = #{userId}
              AND r.created_at >= #{start}
              AND r.created_at < #{end}
            GROUP BY 1
            """)
    List<ProblemActivityVO.Day> problemActivity(@Param("userId") Long userId,
                                                @Param("start") OffsetDateTime start,
                                                @Param("end") OffsetDateTime end);

    /** 某用户的提交记录（分页，按 id 倒序，题目未软删）。 */
    @Select("""
            SELECT r.id            AS id,
                   r.problem_id    AS problem_id,
                   p.pid           AS problem_pid,
                   p.title         AS problem_title,
                   r.language,
                   r.status,
                   r.score,
                   r.time_ms       AS time_ms,
                   r.memory_kb     AS memory_kb,
                   r.created_at    AS created_at
            FROM record r
            JOIN problem p ON p.id = r.problem_id AND p.deleted = false
            WHERE r.user_id = #{userId}
            ORDER BY r.id DESC
            LIMIT #{size} OFFSET #{offset}
            """)
    List<RecordListItemVO> recordsPage(@Param("userId") Long userId,
                                       @Param("size") long size,
                                       @Param("offset") long offset);

    /** 某用户的提交总数（与 recordsPage 同口径）。 */
    @Select("""
            SELECT count(*)
            FROM record r
            JOIN problem p ON p.id = r.problem_id AND p.deleted = false
            WHERE r.user_id = #{userId}
            """)
    long countRecords(@Param("userId") Long userId);

    // ------------------------------------------------------------------
    // 题解（147）——「TA 的题解」区块
    // ------------------------------------------------------------------

    /** 某用户发布的题解总数（软删排除，与题解列表口径一致）。 */
    @Select("""
            SELECT count(*)
            FROM solution s
            WHERE s.author_id = #{userId} AND s.deleted = false AND s.status = 'approved'
            """)
    Integer countSolutions(@Param("userId") Long userId);

    /** 某用户最近 N 条题解摘要（软删排除，created_at DESC；题目 LEFT JOIN，软删/缺失则置空）。 */
    @Select("""
            SELECT s.id            AS id,
                   s.title         AS title,
                   p.pid           AS problem_pid,
                   p.title         AS problem_title,
                   s.views         AS view_count,
                   s.created_at    AS created_at
            FROM solution s
            LEFT JOIN problem p ON p.id = s.problem_id AND p.deleted = false
            WHERE s.author_id = #{userId} AND s.deleted = false AND s.status = 'approved'
            ORDER BY s.created_at DESC
            LIMIT #{limit}
            """)
    List<SolutionSummaryVO> recentSolutions(@Param("userId") Long userId,
                                            @Param("limit") int limit);
}
