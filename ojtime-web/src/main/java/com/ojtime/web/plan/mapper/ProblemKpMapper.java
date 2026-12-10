package com.ojtime.web.plan.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.ojtime.web.plan.dto.KpCountRow;
import com.ojtime.web.plan.dto.ProblemKpVO;
import com.ojtime.web.plan.entity.ProblemKp;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/** 题目标注 Mapper（一题一点，upsert 语义）。 */
public interface ProblemKpMapper extends BaseMapper<ProblemKp> {

    /** 单题标注 upsert（uq_problem_kp_problem 保证一题一点）。 */
    @Insert("INSERT INTO problem_kp (problem_id, kp_id, level) VALUES (#{problemId}, #{kpId}, #{level}) "
            + "ON CONFLICT (problem_id) DO UPDATE "
            + "SET kp_id = EXCLUDED.kp_id, level = EXCLUDED.level, updated_at = now()")
    int upsertLabel(@Param("problemId") Long problemId,
                    @Param("kpId") Long kpId,
                    @Param("level") String level);

    /** 取消某题标注。 */
    @Delete("DELETE FROM problem_kp WHERE problem_id = #{problemId}")
    int deleteByProblem(@Param("problemId") Long problemId);

    /** 每知识点标注题数（同 KpMapper 口径，供导入/列表复用）。 */
    @Select("SELECT pk.kp_id AS \"kpId\", count(*) AS total, "
            + "       count(*) FILTER (WHERE pk.level = 'basic') AS basic, "
            + "       count(*) FILTER (WHERE pk.level = 'adv') AS adv "
            + "FROM problem_kp pk JOIN problem p ON p.id = pk.problem_id AND p.deleted = false "
            + "GROUP BY pk.kp_id")
    List<KpCountRow> countByKp();

    /**
     * 标注列表（分页；按 kp / 档位 / 关键字过滤）。
     * {@code unlabeled=true} 时不返回已标注行，而是走 {@link #listUnlabeled}。
     */
    @Select("<script>"
            + "SELECT pk.problem_id AS \"problemId\", p.pid AS pid, p.title AS title, "
            + "       p.difficulty AS difficulty, pk.kp_id AS \"kpId\", k.name AS \"kpName\", "
            + "       pk.level AS level, pk.updated_at AS \"updatedAt\" "
            + "FROM problem_kp pk "
            + "JOIN problem p ON p.id = pk.problem_id AND p.deleted = false "
            + "JOIN kp k ON k.id = pk.kp_id "
            + "WHERE 1 = 1 "
            + "<if test='kpId != null'> AND pk.kp_id = #{kpId}</if>"
            + "<if test='level != null and level != \"\"'> AND pk.level = #{level}</if>"
            + "<if test='keyword != null and keyword != \"\"'>"
            + "  AND (p.pid ILIKE '%' || #{keyword} || '%' OR p.title ILIKE '%' || #{keyword} || '%')"
            + "</if>"
            + " ORDER BY p.id DESC LIMIT #{limit} OFFSET #{offset}"
            + "</script>")
    List<ProblemKpVO> listLabeled(@Param("kpId") Long kpId,
                                  @Param("level") String level,
                                  @Param("keyword") String keyword,
                                  @Param("limit") int limit,
                                  @Param("offset") int offset);

    /** 标注列表总数（与 {@link #listLabeled} 同条件）。 */
    @Select("<script>"
            + "SELECT count(*) FROM problem_kp pk "
            + "JOIN problem p ON p.id = pk.problem_id AND p.deleted = false "
            + "WHERE 1 = 1 "
            + "<if test='kpId != null'> AND pk.kp_id = #{kpId}</if>"
            + "<if test='level != null and level != \"\"'> AND pk.level = #{level}</if>"
            + "<if test='keyword != null and keyword != \"\"'>"
            + "  AND (p.pid ILIKE '%' || #{keyword} || '%' OR p.title ILIKE '%' || #{keyword} || '%')"
            + "</if>"
            + "</script>")
    long countLabeled(@Param("kpId") Long kpId,
                      @Param("level") String level,
                      @Param("keyword") String keyword);

    /** 未标注题目列表（p 未删且 problem_kp 无行）。 */
    @Select("<script>"
            + "SELECT p.id AS \"problemId\", p.pid AS pid, p.title AS title, p.difficulty AS difficulty "
            + "FROM problem p "
            + "WHERE p.deleted = false AND NOT EXISTS (SELECT 1 FROM problem_kp pk WHERE pk.problem_id = p.id) "
            + "<if test='keyword != null and keyword != \"\"'>"
            + "  AND (p.pid ILIKE '%' || #{keyword} || '%' OR p.title ILIKE '%' || #{keyword} || '%')"
            + "</if>"
            + " ORDER BY p.id DESC LIMIT #{limit} OFFSET #{offset}"
            + "</script>")
    List<ProblemKpVO> listUnlabeled(@Param("keyword") String keyword,
                                    @Param("limit") int limit,
                                    @Param("offset") int offset);

    /** 未标注题目总数。 */
    @Select("<script>"
            + "SELECT count(*) FROM problem p "
            + "WHERE p.deleted = false AND NOT EXISTS (SELECT 1 FROM problem_kp pk WHERE pk.problem_id = p.id) "
            + "<if test='keyword != null and keyword != \"\"'>"
            + "  AND (p.pid ILIKE '%' || #{keyword} || '%' OR p.title ILIKE '%' || #{keyword} || '%')"
            + "</if>"
            + "</script>")
    long countUnlabeled(@Param("keyword") String keyword);

    /** 按题目取标注（一题一点；未标注返回 null）。 */
    @Select("SELECT * FROM problem_kp WHERE problem_id = #{problemId}")
    ProblemKp findByProblem(@Param("problemId") Long problemId);

    /**
     * 推题候选随机选题（方案 §4.2 公共过滤条件）：
     * 匹配 kp+档位、题目未软删且公开、该生从未 AC、近 N 天任务项未出现、不在本组排除集。
     * excludeProblemIds 为空时不加 IN 条件。
     */
    @Select("<script>"
            + "SELECT pk.problem_id FROM problem_kp pk "
            + "JOIN problem p ON p.id = pk.problem_id "
            + "WHERE pk.kp_id = #{kpId} AND pk.level = #{level} "
            + "  AND p.deleted = false AND p.is_public = true "
            + "  AND NOT EXISTS (SELECT 1 FROM record r "
            + "                  WHERE r.user_id = #{studentId} AND r.problem_id = pk.problem_id "
            + "                    AND r.status = 'AC') "
            + "  AND NOT EXISTS (SELECT 1 FROM task_item ti2 "
            + "                  JOIN task_group tg2 ON tg2.id = ti2.group_id "
            + "                  WHERE ti2.problem_id = pk.problem_id AND tg2.student_id = #{studentId} "
            + "                    AND tg2.created_at >= now() - (#{recentDays} || ' days')::interval) "
            + "  <if test='excludeProblemIds != null and excludeProblemIds.size() > 0'>"
            + "    AND pk.problem_id NOT IN "
            + "    <foreach collection='excludeProblemIds' item='x' open='(' separator=',' close=')'>#{x}</foreach>"
            + "  </if>"
            + "ORDER BY random() LIMIT 1"
            + "</script>")
    Long pickCandidate(@Param("kpId") Long kpId,
                       @Param("level") String level,
                       @Param("studentId") Long studentId,
                       @Param("recentDays") int recentDays,
                       @Param("excludeProblemIds") List<Long> excludeProblemIds);

    /**
     * 掌握点提高练习候选（§4.2 第 3b 步）：kp 集合内 adv 标注题，其余公共过滤同上。
     */
    @Select("<script>"
            + "SELECT pk.problem_id FROM problem_kp pk "
            + "JOIN problem p ON p.id = pk.problem_id "
            + "WHERE pk.level = 'adv' "
            + "  AND p.deleted = false AND p.is_public = true "
            + "  AND pk.kp_id IN "
            + "  <foreach collection='kpIds' item='k' open='(' separator=',' close=')'>#{k}</foreach>"
            + "  AND NOT EXISTS (SELECT 1 FROM record r "
            + "                  WHERE r.user_id = #{studentId} AND r.problem_id = pk.problem_id "
            + "                    AND r.status = 'AC') "
            + "  AND NOT EXISTS (SELECT 1 FROM task_item ti2 "
            + "                  JOIN task_group tg2 ON tg2.id = ti2.group_id "
            + "                  WHERE ti2.problem_id = pk.problem_id AND tg2.student_id = #{studentId} "
            + "                    AND tg2.created_at >= now() - (#{recentDays} || ' days')::interval) "
            + "  <if test='excludeProblemIds != null and excludeProblemIds.size() > 0'>"
            + "    AND pk.problem_id NOT IN "
            + "    <foreach collection='excludeProblemIds' item='x' open='(' separator=',' close=')'>#{x}</foreach>"
            + "  </if>"
            + "ORDER BY random() LIMIT 1"
            + "</script>")
    Long pickMasteredAdv(@Param("kpIds") List<Long> kpIds,
                         @Param("studentId") Long studentId,
                         @Param("recentDays") int recentDays,
                         @Param("excludeProblemIds") List<Long> excludeProblemIds);

    /**
     * 某点 adv 可用池大小：未软删/公开、且该生尚未 AC 的 adv 标注题（§4.1 降档判定）。
     */
    @Select("SELECT count(*) FROM problem_kp pk "
            + "JOIN problem p ON p.id = pk.problem_id "
            + "WHERE pk.kp_id = #{kpId} AND pk.level = 'adv' "
            + "  AND p.deleted = false AND p.is_public = true "
            + "  AND NOT EXISTS (SELECT 1 FROM record r "
            + "                  WHERE r.user_id = #{studentId} AND r.problem_id = pk.problem_id "
            + "                    AND r.status = 'AC')")
    long countAdvAvailable(@Param("kpId") Long kpId, @Param("studentId") Long studentId);

    /** 全部已标注行（难度批量重算用；含软删题标记由调用方过滤）。 */
    @Select("SELECT pk.problem_id AS \"problemId\", p.pid AS pid, p.title AS title, "
            + "       p.difficulty AS difficulty, pk.kp_id AS \"kpId\", pk.level AS level "
            + "FROM problem_kp pk JOIN problem p ON p.id = pk.problem_id")
    List<ProblemKpVO> listAllLabeled();
}
