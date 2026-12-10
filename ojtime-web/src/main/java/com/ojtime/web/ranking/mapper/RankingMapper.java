package com.ojtime.web.ranking.mapper;

import com.ojtime.web.ranking.dto.RankingRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 排行榜聚合查询 Mapper（全部 SQL 层聚合，无 N+1）。
 *
 * <p>口径：</p>
 * <ul>
 *   <li><b>ac</b>：总 AC 去重题数（{@code record.status='AC'} 且题目未软删）。</li>
 *   <li><b>active</b>：近 7 天「首次 AC」的去重题数（与进度看板 weekAc 口径一致）。</li>
 *   <li><b>coin</b>：{@code users.coin_total}（累计哇点）。</li>
 * </ul>
 * 三榜均只列 value &gt; 0 的用户，按 value 降序、userId 升序，取前 limit 名。
 *
 * <p><b>班级筛选（可选，2026-09-24）</b>：传入 {@code clazzId} 非空时，只统计该班级成员
 * （{@code clazz_member}）。为保证「一个班成员关系只算一次、不放大聚合值」，统一以
 * 子查询 {@code (SELECT DISTINCT user_id FROM clazz_member WHERE clazz_id = ?)} 半连接（semi-join）过滤，
 * <b>而不是</b>直接 JOIN {@code clazz_member} 表（后者在历史脏数据/重复成员行下会翻倍计数）。
 * 传入 {@code clazzId} 为 null 时为全站榜，行为与引入该参数前完全一致。</p>
 *
 * <p><b>排行榜显示开关（阶段206）</b>：教师/管理员（持 {@code identity.teacher} /
 * {@code identity.admin} 身份权限点）默认不上榜，仅当 {@code users.show_in_ranking = true}
 * 时才显示；学生（非 staff）始终上榜，不受该开关影响。班级筛选子查询同样排除 staff。</p>
 */
@Mapper
public interface RankingMapper {

    /** AC 榜：总 AC 去重题数。 */
    @Select("""
            <script>
            SELECT u.id       AS user_id,
                   u.username AS username,
                   u.realname AS realname,
                   count(DISTINCT r.problem_id) AS "value"
            FROM users u
            JOIN record r  ON r.user_id = u.id AND r.status = 'AC'
            JOIN problem p ON p.id = r.problem_id AND p.deleted = false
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
            WHERE (
              -- 非 staff 用户始终上榜；staff 仅当 show_in_ranking=true 时上榜（阶段206）
              u.id NOT IN (
                SELECT DISTINCT ur.user_id FROM user_role ur
                JOIN role r ON r.id = ur.role_id
                WHERE jsonb_exists_any(r.permissions::jsonb, array['identity.teacher','identity.admin'])
              )
              OR u.show_in_ranking = true
            )
            GROUP BY u.id, u.username, u.realname
            ORDER BY "value" DESC, u.id ASC
            LIMIT #{limit} OFFSET #{offset}
            </script>
            """)
    List<RankingRow> topAc(@Param("limit") int limit, @Param("offset") int offset, @Param("clazzId") Long clazzId);

    /** 活跃榜：近 7 天首次 AC 的去重题数。 */
    @Select("""
            <script>
            WITH first_ac AS (
                SELECT r.user_id, r.problem_id, min(r.created_at) AS first_at
                FROM record r
                JOIN problem p ON p.id = r.problem_id AND p.deleted = false
                WHERE r.status = 'AC'
                GROUP BY r.user_id, r.problem_id
            )
            SELECT u.id       AS user_id,
                   u.username AS username,
                   u.realname AS realname,
                   count(*)   AS "value"
            FROM first_ac fa
            JOIN users u ON u.id = fa.user_id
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
            WHERE fa.first_at >= now() - interval '7 days'
              AND (
                -- 非 staff 用户始终上榜；staff 仅当 show_in_ranking=true 时上榜（阶段206）
                u.id NOT IN (
                  SELECT DISTINCT ur.user_id FROM user_role ur
                  JOIN role r ON r.id = ur.role_id
                  WHERE jsonb_exists_any(r.permissions::jsonb, array['identity.teacher','identity.admin'])
                )
                OR u.show_in_ranking = true
              )
            GROUP BY u.id, u.username, u.realname
            ORDER BY "value" DESC, u.id ASC
            LIMIT #{limit} OFFSET #{offset}
            </script>
            """)
    List<RankingRow> topActive(@Param("limit") int limit, @Param("offset") int offset, @Param("clazzId") Long clazzId);

    /** 哇点榜：累计哇点（coin_total 只增不减）。 */
    @Select("""
            <script>
            SELECT u.id         AS user_id,
                   u.username   AS username,
                   u.realname   AS realname,
                   u.coin_total AS "value"
            FROM users u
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
            WHERE u.coin_total > 0
              AND (
                -- 非 staff 用户始终上榜；staff 仅当 show_in_ranking=true 时上榜（阶段206）
                u.id NOT IN (
                  SELECT DISTINCT ur.user_id FROM user_role ur
                  JOIN role r ON r.id = ur.role_id
                  WHERE jsonb_exists_any(r.permissions::jsonb, array['identity.teacher','identity.admin'])
                )
                OR u.show_in_ranking = true
              )
            ORDER BY u.coin_total DESC, u.id ASC
            LIMIT #{limit} OFFSET #{offset}
            </script>
            """)
    List<RankingRow> topCoin(@Param("limit") int limit, @Param("offset") int offset, @Param("clazzId") Long clazzId);
}
