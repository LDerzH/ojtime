package com.ojtime.web.plan.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.ojtime.web.plan.entity.StudentKpSolve;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;

/**
 * 「自己做出」计数幂等台账 Mapper（方案 §2.8 / §4.1）。
 *
 * <p>一题一生只入账一次（uq_student_kp_solve）；重测/重复回调靠 ON CONFLICT DO NOTHING
 * 挡住，返回值 0 表示未实际插入，调用方不得再加 solved。</p>
 */
public interface StudentKpSolveMapper extends BaseMapper<StudentKpSolve> {

    /**
     * 台账入账（幂等）。
     *
     * @return 1=实际插入（本次计数生效）；0=该生该题已入账（跳过计数）
     */
    @Insert("INSERT INTO student_kp_solve (student_id, problem_id, kp_id, level, submission_id, counted) "
            + "VALUES (#{studentId}, #{problemId}, #{kpId}, #{level}, #{submissionId}, true) "
            + "ON CONFLICT (student_id, problem_id) DO NOTHING")
    int insertIgnore(@Param("studentId") Long studentId,
                     @Param("problemId") Long problemId,
                     @Param("kpId") Long kpId,
                     @Param("level") String level,
                     @Param("submissionId") Long submissionId);
}
