package com.ojtime.web.stats.mapper;

import com.ojtime.web.stats.dto.ClazzOverviewVO;
import com.ojtime.web.stats.dto.MatrixCellRow;
import com.ojtime.web.stats.dto.ProblemBriefVO;
import com.ojtime.web.stats.dto.StudentBriefVO;
import com.ojtime.web.stats.dto.StuckVO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 进度看板聚合查询 Mapper。
 *
 * <p>全部为 SQL 层聚合（GROUP BY / FILTER / 去重），避免 N+1；仅统计未软删的
 * {@code problem} 与未软删的班级成员。列名 → 属性名依赖全局
 * {@code map-underscore-to-camel-case} 配置。</p>
 */
@Mapper
public interface StatsMapper {

    /**
     * 班级学生进度概览（一条查询同时算出提交数 / 去重 AC 数 / 近 7 天首次 AC 数 / 最近提交时间）。
     */
    @Select("""
            WITH stu AS (
                SELECT user_id
                FROM clazz_member
                WHERE clazz_id = #{clazzId} AND role = 0
            ),
            agg AS (
                SELECT r.user_id,
                       count(*)                                                     AS submit_count,
                       count(DISTINCT r.problem_id) FILTER (WHERE r.status = 'AC')  AS ac_count,
                       max(r.created_at)                                            AS last_submit_at
                FROM record r
                JOIN stu ON stu.user_id = r.user_id
                JOIN problem p ON p.id = r.problem_id AND p.deleted = false
                GROUP BY r.user_id
            ),
            first_ac AS (
                SELECT r.user_id, r.problem_id, min(r.created_at) AS first_ac_at
                FROM record r
                JOIN stu ON stu.user_id = r.user_id
                JOIN problem p ON p.id = r.problem_id AND p.deleted = false
                WHERE r.status = 'AC'
                GROUP BY r.user_id, r.problem_id
            ),
            week_ac AS (
                SELECT user_id, count(*) AS week_ac
                FROM first_ac
                WHERE first_ac_at >= now() - interval '7 days'
                GROUP BY user_id
            )
            SELECT s.user_id,
                   u.username,
                   u.realname,
                   COALESCE(a.ac_count, 0)     AS ac_count,
                   COALESCE(a.submit_count, 0) AS submit_count,
                   COALESCE(w.week_ac, 0)      AS week_ac,
                   a.last_submit_at
            FROM stu s
            JOIN users u ON u.id = s.user_id
            LEFT JOIN agg a ON a.user_id = s.user_id
            LEFT JOIN week_ac w ON w.user_id = s.user_id
            ORDER BY COALESCE(a.ac_count, 0) DESC, s.user_id
            """)
    List<ClazzOverviewVO> overviewByClazz(@Param("clazzId") Long clazzId);

    /** 班级学生名单（矩阵行头）。 */
    @Select("""
            SELECT u.id, u.username, u.realname
            FROM clazz_member cm
            JOIN users u ON u.id = cm.user_id
            WHERE cm.clazz_id = #{clazzId} AND cm.role = 0
            ORDER BY u.id
            """)
    List<StudentBriefVO> studentsOfClazz(@Param("clazzId") Long clazzId);

    /** 训练题单题目列表（矩阵列头，仅未软删题目，按题单顺序）。 */
    @Select("""
            SELECT p.id, p.pid, p.title
            FROM training_problem tp
            JOIN problem p ON p.id = tp.problem_id
            WHERE tp.training_id = #{trainingId} AND p.deleted = false
            ORDER BY tp.sort_order ASC, p.id ASC
            """)
    List<ProblemBriefVO> problemsOfTraining(@Param("trainingId") Long trainingId);

    /**
     * 训练矩阵单元格（一条 join 聚合查询）：对「班级学生 × 题单题目」的交叠提交做 group by，
     * solved = 存在 AC，attempts = 提交次数。
     */
    @Select("""
            SELECT r.user_id,
                   r.problem_id,
                   bool_or(r.status = 'AC') AS solved,
                   count(*)                 AS attempts
            FROM record r
            WHERE r.user_id IN (
                      SELECT user_id FROM clazz_member
                      WHERE clazz_id = #{clazzId} AND role = 0)
              AND r.problem_id IN (
                      SELECT tp.problem_id FROM training_problem tp
                      JOIN problem p ON p.id = tp.problem_id
                      WHERE tp.training_id = #{trainingId} AND p.deleted = false)
            GROUP BY r.user_id, r.problem_id
            """)
    List<MatrixCellRow> trainingCells(@Param("clazzId") Long clazzId,
                                      @Param("trainingId") Long trainingId);

    /** 该学生近期提交（按 id 倒序，最多 limit 条）。 */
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
            LIMIT #{limit}
            """)
    List<com.ojtime.web.record.dto.RecordListItemVO> recentRecords(@Param("userId") Long userId,
                                                                   @Param("limit") int limit);

    /** 该学生已 AC 的题目（去重）。 */
    @Select("""
            SELECT DISTINCT p.id AS id, p.pid, p.title
            FROM record r
            JOIN problem p ON p.id = r.problem_id
            WHERE r.user_id = #{userId} AND r.status = 'AC' AND p.deleted = false
            ORDER BY p.pid
            """)
    List<ProblemBriefVO> solvedProblems(@Param("userId") Long userId);

    /** 卡点：同题 ≥2 次 WA 且从未 AC。 */
    @Select("""
            SELECT r.problem_id AS problem_id,
                   p.pid,
                   p.title,
                   count(*) FILTER (WHERE r.status = 'WA') AS wa_count
            FROM record r
            JOIN problem p ON p.id = r.problem_id
            WHERE r.user_id = #{userId} AND p.deleted = false
            GROUP BY r.problem_id, p.pid, p.title
            HAVING count(*) FILTER (WHERE r.status = 'WA') >= 2
               AND count(*) FILTER (WHERE r.status = 'AC') = 0
            ORDER BY wa_count DESC, r.problem_id
            """)
    List<StuckVO> stuckProblems(@Param("userId") Long userId);

    /** 判断某学生是否落在「当前用户可见的班级」内（teacher owner 或 member role=1；用于越权拦截）。 */
    @Select("""
            SELECT count(*)
            FROM clazz_member sm
            JOIN clazz c ON c.id = sm.clazz_id
            WHERE sm.user_id = #{studentId}
              AND sm.role = 0
              AND c.deleted = false
              AND (
                    c.owner_id = #{me}
                    OR EXISTS (
                        SELECT 1 FROM clazz_member tm
                        WHERE tm.clazz_id = c.id AND tm.user_id = #{me} AND tm.role = 1
                    )
                  )
            """)
    long countStudentInMyClazz(@Param("me") Long me, @Param("studentId") Long studentId);
}
