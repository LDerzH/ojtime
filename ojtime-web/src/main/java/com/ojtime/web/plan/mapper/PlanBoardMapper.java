package com.ojtime.web.plan.mapper;

import com.ojtime.web.plan.dto.BoardStudentRow;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 掌握表（教练看板）只读 Mapper —— B3。
 *
 * <p>班级成员走 clazz_member(role=0) JOIN users；关键字过滤用户名/姓名。
 * 纯 SQL 投影，不放业务逻辑；状态矩阵拼装在 PlanBoardService。</p>
 */
public interface PlanBoardMapper {

    /** 全班学生总数（与 {@link #listClassStudents} 同条件，分页用）。 */
    @Select("<script>"
            + "SELECT count(*) FROM clazz_member m "
            + "JOIN users u ON u.id = m.user_id "
            + "WHERE m.clazz_id = #{classId} AND m.role = 0 "
            + "<if test='keyword != null and keyword != \"\"'>"
            + "  AND (u.username ILIKE '%' || #{keyword} || '%' "
            + "       OR u.realname ILIKE '%' || #{keyword} || '%')"
            + "</if>"
            + "</script>")
    long countClassStudents(@Param("classId") Long classId,
                            @Param("keyword") String keyword);

    /** 全班学生分页（id 升序，保证翻页稳定）。 */
    @Select("<script>"
            + "SELECT u.id AS \"userId\", u.username AS username, u.realname AS realname, "
            + "       u.status AS status "
            + "FROM clazz_member m "
            + "JOIN users u ON u.id = m.user_id "
            + "WHERE m.clazz_id = #{classId} AND m.role = 0 "
            + "<if test='keyword != null and keyword != \"\"'>"
            + "  AND (u.username ILIKE '%' || #{keyword} || '%' "
            + "       OR u.realname ILIKE '%' || #{keyword} || '%')"
            + "</if>"
            + " ORDER BY u.id ASC LIMIT #{limit} OFFSET #{offset}"
            + "</script>")
    List<BoardStudentRow> listClassStudents(@Param("classId") Long classId,
                                            @Param("keyword") String keyword,
                                            @Param("limit") int limit,
                                            @Param("offset") int offset);

    /** 全班学生 id（CSV 全量导出 / 列统计用）。 */
    @Select("SELECT user_id FROM clazz_member WHERE clazz_id = #{classId} AND role = 0 ORDER BY user_id")
    List<Long> allClassStudentIds(@Param("classId") Long classId);
}
