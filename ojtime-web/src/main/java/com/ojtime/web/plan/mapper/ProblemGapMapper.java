package com.ojtime.web.plan.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.ojtime.web.plan.entity.ProblemGap;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/**
 * 缺题登记 Mapper（方案 §2.6）。
 *
 * <p>open 态按 (kp_id, level) 部分唯一索引合并：插入用 ON CONFLICT DO NOTHING 幂等；
 * student_count 不做简单 +1，每次触发都按「当前在该点 learning/retest 的 distinct 学生」
 * 重算（第一步无独立受影响学生表的近似口径，报告中列明，待第三步精确化）。</p>
 */
public interface ProblemGapMapper extends BaseMapper<ProblemGap> {

    /** 取某 (kp, 档位) 的 open 缺题记录；无则 null。 */
    @Select("SELECT * FROM problem_gap WHERE kp_id = #{kpId} AND level = #{level} AND status = 'open' LIMIT 1")
    ProblemGap findOpen(@Param("kpId") Long kpId, @Param("level") String level);

    /**
     * 幂等登记 open 缺题（命中部分唯一索引则不插入、不报错）。
     * 部分索引冲突目标必须带 WHERE 子句。
     */
    @Insert("INSERT INTO problem_gap (kp_id, level, student_count, status) "
            + "VALUES (#{kpId}, #{level}, 1, 'open') "
            + "ON CONFLICT (kp_id, level) WHERE status = 'open' DO NOTHING")
    int insertOpenIgnore(@Param("kpId") Long kpId, @Param("level") String level);

    /**
     * 按触发时刻 distinct 学生重算 student_count：
     * 口径 = 当前在该知识点处于 learning/retest 的学生数（真正需要该档题目的人群）。
     */
    @Update("UPDATE problem_gap g SET student_count = ("
            + "  SELECT count(DISTINCT sk.student_id) FROM student_kp sk "
            + "  WHERE sk.kp_id = g.kp_id AND sk.state IN ('learning','retest')"
            + ") WHERE g.kp_id = #{kpId} AND g.level = #{level} AND g.status = 'open'")
    int recomputeStudentCount(@Param("kpId") Long kpId, @Param("level") String level);
}
