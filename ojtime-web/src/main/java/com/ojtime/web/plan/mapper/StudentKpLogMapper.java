package com.ojtime.web.plan.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.ojtime.web.plan.entity.StudentKpLog;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/** 四态变化日志 Mapper；写入用 BaseMapper.insert，changeState 统一封装在 StudentKpStateService。 */
public interface StudentKpLogMapper extends BaseMapper<StudentKpLog> {

    /** 单生单点日志分页（最新在前，抽屉明细用）。 */
    @Select("SELECT * FROM student_kp_log "
            + "WHERE student_id = #{studentId} AND kp_id = #{kpId} "
            + "ORDER BY id DESC LIMIT #{limit} OFFSET #{offset}")
    java.util.List<StudentKpLog> pageByStudentKp(@Param("studentId") Long studentId,
                                                 @Param("kpId") Long kpId,
                                                 @Param("limit") int limit,
                                                 @Param("offset") int offset);

    /** 单生单点日志总数。 */
    @Select("SELECT count(*) FROM student_kp_log "
            + "WHERE student_id = #{studentId} AND kp_id = #{kpId}")
    long countByStudentKp(@Param("studentId") Long studentId, @Param("kpId") Long kpId);
}
