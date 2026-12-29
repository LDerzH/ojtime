package com.ojtime.web.role.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.ojtime.web.role.dto.RoleCountRow;
import com.ojtime.web.role.entity.UserRole;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;
import com.ojtime.web.role.StudentCommunityGrant;

/**
 * 用户-角色关联 Mapper（阶段31）。
 */
public interface UserRoleMapper extends BaseMapper<UserRole> {

    @Select("SELECT u.id, u.username FROM user_role ur JOIN users u ON u.id=ur.user_id " +
            "WHERE ur.role_id=#{roleId} ORDER BY u.id LIMIT #{limit} OFFSET #{offset}")
    List<com.ojtime.web.role.dto.RoleUserVO> listRoleUsers(@Param("roleId") Long roleId,
            @Param("limit") int limit, @Param("offset") int offset);

    @Select("""
            SELECT g.solution_review, g.problem_edit, g.problem_data,
                   g.record_rejudge, g.discuss_review, g.content_review
            FROM student_community_grant g
            JOIN users u ON u.id=g.user_id AND u.campus_id=g.campus_id
            WHERE g.user_id=#{userId}
            """)
    StudentCommunityGrant studentCommunityGrant(@Param("userId") Long userId);

    @Insert("""
            INSERT INTO student_community_grant(
              user_id, campus_id, solution_review, problem_edit,
              problem_data, record_rejudge, discuss_review, content_review)
            VALUES(
              #{userId}, #{campusId}, #{solutionReview}, #{problemEdit},
              #{problemData}, #{recordRejudge}, #{discussReview}, #{contentReview})
            ON CONFLICT(user_id) DO UPDATE SET campus_id=excluded.campus_id,
              solution_review=excluded.solution_review, problem_edit=excluded.problem_edit,
              problem_data=excluded.problem_data, record_rejudge=excluded.record_rejudge,
              discuss_review=excluded.discuss_review, content_review=excluded.content_review
            """)
    void saveStudentCommunityGrant(@Param("userId") Long userId, @Param("campusId") Long campusId,
            @Param("solutionReview") boolean solutionReview, @Param("problemEdit") boolean problemEdit,
            @Param("problemData") boolean problemData, @Param("recordRejudge") boolean recordRejudge,
            @Param("discussReview") boolean discussReview, @Param("contentReview") boolean contentReview);

    @Delete("DELETE FROM student_community_grant WHERE user_id=#{userId} AND campus_id=#{campusId}")
    void deleteStudentCommunityGrant(@Param("userId") Long userId, @Param("campusId") Long campusId);

    /** 每个角色绑定的用户数（role_id → 人数）。 */
    @Select("SELECT role_id AS roleId, count(*) AS cnt FROM user_role GROUP BY role_id")
    List<RoleCountRow> countByRole();

    /**
     * 批量导入用：挂角色，重复则忽略（幂等）。
     *
     * @return 受影响行数（1=新增，0=已存在被忽略）
     */
    @Insert("INSERT INTO user_role(user_id, role_id) VALUES (#{userId}, #{roleId}) " +
            "ON CONFLICT (user_id, role_id) DO NOTHING")
    int insertIgnore(@Param("userId") Long userId, @Param("roleId") Long roleId);

    /**
     * 持有「身份标识」权限点（identity.teacher / identity.admin）的角色的全部用户 id（阶段55）。
     *
     * <p>供 {@code RealnameMasker} 判定「被查看者是否教师」（教师真名始终对学生可见）。
     * 用 JSONB 包含运算在库内判定，避免逐个角色解析 JSON。</p>
     */
    @Select("SELECT DISTINCT ur.user_id FROM user_role ur " +
            "JOIN role r ON r.id = ur.role_id " +
            "WHERE jsonb_exists_any(r.permissions::jsonb, array['identity.teacher','identity.admin'])")
    List<Long> selectStaffUserIds();
}
