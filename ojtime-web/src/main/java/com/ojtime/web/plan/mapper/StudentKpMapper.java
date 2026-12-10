package com.ojtime.web.plan.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.ojtime.web.plan.dto.KpRefCountRow;
import com.ojtime.web.plan.entity.StudentKp;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 每生每点掌握状态 Mapper。
 *
 * <p>B3 起承载四态状态机：行级悲观锁（FOR UPDATE，配合
 * {@link PlanLockMapper} 学生级咨询锁使用）、懒建、看板矩阵查询。</p>
 */
public interface StudentKpMapper extends BaseMapper<StudentKp> {

    /** 每知识点有状态的学生行数。 */
    @Select("SELECT kp_id AS \"kpId\", count(*) AS cnt FROM student_kp GROUP BY kp_id")
    List<KpRefCountRow> countByKp();

    /** 行级锁取单点状态；无行返回 null（调用方负责懒建）。必须在事务内调用。 */
    @Select("SELECT * FROM student_kp WHERE student_id = #{studentId} AND kp_id = #{kpId} FOR UPDATE")
    StudentKp lockOne(@Param("studentId") Long studentId, @Param("kpId") Long kpId);

    /** 不取锁的单点查询（只读场景 / 开放检查前置判定）。 */
    @Select("SELECT * FROM student_kp WHERE student_id = #{studentId} AND kp_id = #{kpId}")
    StudentKp findOne(@Param("studentId") Long studentId, @Param("kpId") Long kpId);

    /** 某学生全部状态行（学生明细 / 调试用）。 */
    @Select("SELECT * FROM student_kp WHERE student_id = #{studentId} ORDER BY kp_id")
    List<StudentKp> listByStudent(@Param("studentId") Long studentId);

    /**
     * 看板矩阵：一批学生 × 一批知识点的状态行（单查询，缺失格子由服务端补 unlearned）。
     * 任一入参为空时返回空列表（服务端先挡，避免生成非法 IN SQL）。
     */
    @Select("<script>"
            + "SELECT * FROM student_kp WHERE student_id IN "
            + "<foreach collection='studentIds' item='s' open='(' separator=',' close=')'>#{s}</foreach> "
            + "AND kp_id IN "
            + "<foreach collection='kpIds' item='k' open='(' separator=',' close=')'>#{k}</foreach>"
            + "</script>")
    List<StudentKp> listForBoard(@Param("studentIds") List<Long> studentIds,
                                 @Param("kpIds") List<Long> kpIds);

    /**
     * 到期复测点（§4.2 第 1 步）：retest 且 retest_due_at 已到期，到期早的优先，限量。
     */
    @Select("SELECT * FROM student_kp WHERE student_id = #{studentId} AND state = 'retest' "
            + "AND retest_due_at IS NOT NULL AND retest_due_at <= now() "
            + "ORDER BY retest_due_at ASC, id ASC LIMIT #{limit}")
    List<StudentKp> listDueRetests(@Param("studentId") Long studentId, @Param("limit") int limit);

    /**
     * 学习中知识点（§4.2 第 2 步）：进入 learning 最早的 max-active 个。
     */
    @Select("SELECT * FROM student_kp WHERE student_id = #{studentId} AND state = 'learning' "
            + "ORDER BY state_since ASC, id ASC LIMIT #{limit}")
    List<StudentKp> listLearningActives(@Param("studentId") Long studentId, @Param("limit") int limit);

    /** 该生全部掌握点 id（§4.2 第 3b 步 adv 练习池）。 */
    @Select("SELECT kp_id FROM student_kp WHERE student_id = #{studentId} AND state = 'mastered' ORDER BY id")
    List<Long> listMasteredKpIds(@Param("studentId") Long studentId);

    /**
     * 全班学生的全部状态行（列统计用，不分页；班额几十人 × 知识点几十个，量级可接受）。
     */
    @Select("SELECT sk.* FROM student_kp sk "
            + "JOIN clazz_member m ON m.user_id = sk.student_id AND m.role = 0 "
            + "WHERE m.clazz_id = #{classId}")
    List<StudentKp> listByClass(@Param("classId") Long classId);
}
