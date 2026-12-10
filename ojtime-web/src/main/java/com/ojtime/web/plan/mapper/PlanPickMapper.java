package com.ojtime.web.plan.mapper;

import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 推题候选选题 Mapper（方案 §4.2）。
 *
 * <p>公共过滤口径：problem_kp 匹配知识点+档位，problem 未软删且公开，
 * 该生从未 AC（record 无 AC 行），近 7 天任务项未出现过，且不在本组已选集合。
 * 同条件 ORDER BY random() LIMIT 1。</p>
 */
public interface PlanPickMapper {

    /**
     * 按知识点 + 档位随机选一道候选题；无候选返回 null。
     *
     * @param excludeProblemIds 本组已选/已用题 id（service 保证非空，空时传 [-1]）
     */
    @Select("<script>"
            + "SELECT pk.problem_id FROM problem_kp pk "
            + "JOIN problem p ON p.id = pk.problem_id "
            + "WHERE pk.kp_id = #{kpId} AND pk.level = #{level} "
            + "AND p.deleted = false AND p.is_public = true "
            + "AND NOT EXISTS (SELECT 1 FROM record r WHERE r.user_id = #{studentId} "
            + "                 AND r.problem_id = pk.problem_id AND r.status = 'AC') "
            + "AND NOT EXISTS (SELECT 1 FROM task_item ti "
            + "                 JOIN task_group tg ON tg.id = ti.group_id "
            + "                 WHERE ti.problem_id = pk.problem_id AND tg.student_id = #{studentId} "
            + "                 AND tg.created_at >= now() - INTERVAL '7 days') "
            + "AND pk.problem_id NOT IN "
            + "<foreach collection='excludeProblemIds' item='x' open='(' separator=',' close=')'>#{x}</foreach> "
            + "ORDER BY random() LIMIT 1"
            + "</script>")
    Long pickCandidate(@Param("studentId") Long studentId,
                       @Param("kpId") Long kpId,
                       @Param("level") String level,
                       @Param("excludeProblemIds") List<Long> excludeProblemIds);

    /**
     * 该知识点当前可做的提高题池大小（未 AC、公开、未删）。
     * 状态机 learning → retest 判断「无提高题可做」用（方案 §4.1 验收 8）。
     */
    @Select("SELECT count(*) FROM problem_kp pk "
            + "JOIN problem p ON p.id = pk.problem_id "
            + "WHERE pk.kp_id = #{kpId} AND pk.level = 'adv' "
            + "AND p.deleted = false AND p.is_public = true "
            + "AND NOT EXISTS (SELECT 1 FROM record r WHERE r.user_id = #{studentId} "
            + "                 AND r.problem_id = pk.problem_id AND r.status = 'AC')")
    long countAdvPool(@Param("studentId") Long studentId, @Param("kpId") Long kpId);

    /**
     * 填空第 3b 步：从该生已掌握（mastered）知识点的提高题里随机选一道练习
     * （不改变掌握状态；同样受从未 AC / 7 天去重 / 本组已选约束）。
     */
    @Select("<script>"
            + "SELECT pk.problem_id FROM problem_kp pk "
            + "JOIN problem p ON p.id = pk.problem_id "
            + "JOIN student_kp sk ON sk.kp_id = pk.kp_id AND sk.student_id = #{studentId} "
            + "WHERE sk.state = 'mastered' AND pk.level = 'adv' "
            + "AND p.deleted = false AND p.is_public = true "
            + "AND NOT EXISTS (SELECT 1 FROM record r WHERE r.user_id = #{studentId} "
            + "                 AND r.problem_id = pk.problem_id AND r.status = 'AC') "
            + "AND NOT EXISTS (SELECT 1 FROM task_item ti "
            + "                 JOIN task_group tg ON tg.id = ti.group_id "
            + "                 WHERE ti.problem_id = pk.problem_id AND tg.student_id = #{studentId} "
            + "                 AND tg.created_at >= now() - INTERVAL '7 days') "
            + "AND pk.problem_id NOT IN "
            + "<foreach collection='excludeProblemIds' item='x' open='(' separator=',' close=')'>#{x}</foreach> "
            + "ORDER BY random() LIMIT 1"
            + "</script>")
    Long pickMasteredAdv(@Param("studentId") Long studentId,
                         @Param("excludeProblemIds") List<Long> excludeProblemIds);
}
