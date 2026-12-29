package com.ojtime.web.clazz.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.ojtime.web.clazz.entity.Clazz;
import com.ojtime.web.clazz.entity.ClazzFeature;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * 班级功能开关 Mapper（阶段68）。
 */
public interface ClazzFeatureMapper extends BaseMapper<ClazzFeature> {

    /**
     * 幂等写开关：存在则更新，不存在则插入。
     *
     * @return 受影响行数
     */
    @Insert("INSERT INTO clazz_feature(clazz_id, feature, enabled, updated_at) " +
            "VALUES (#{clazzId}, #{feature}, #{enabled}, now()) " +
            "ON CONFLICT (clazz_id, feature) DO UPDATE SET enabled = EXCLUDED.enabled, updated_at = now()")
    int upsert(@Param("clazzId") Long clazzId,
               @Param("feature") String feature,
               @Param("enabled") boolean enabled);

    @Select("""
            SELECT coalesce(bool_or(coalesce(f.enabled, #{defaultEnabled})), #{defaultEnabled})
            FROM clazz_member m JOIN clazz c ON c.id = m.clazz_id AND NOT c.deleted
            LEFT JOIN clazz_feature f ON f.clazz_id = c.id AND f.feature = #{feature}
            WHERE m.user_id = #{userId}
            """)
    boolean enabledForStudent(@Param("userId") long userId, @Param("feature") String feature,
                              @Param("defaultEnabled") boolean defaultEnabled);

    @Select("""
            SELECT c.id, c.name, teacher.id AS ai_teacher_id
            FROM clazz_member m JOIN clazz c ON c.id = m.clazz_id AND NOT c.deleted
            JOIN clazz_feature f ON f.clazz_id = c.id AND f.feature = #{feature} AND f.enabled

            LEFT JOIN users teacher ON teacher.id = c.ai_teacher_id
                AND (teacher.id = c.owner_id OR (
                    teacher.campus_id = c.campus_id AND EXISTS (
                        SELECT FROM clazz_member cm WHERE cm.clazz_id = c.id AND cm.user_id = teacher.id
                    )))
                AND EXISTS (
                    SELECT FROM user_role ur JOIN role r ON r.id = ur.role_id
                    WHERE ur.user_id = teacher.id
                      AND jsonb_exists_any(r.permissions::jsonb, array['identity.teacher', 'identity.admin'])
                )
            WHERE m.user_id = #{userId}
            ORDER BY c.id
            LIMIT 1
            """)
    Clazz selectAnswerClass(@Param("userId") long userId, @Param("feature") String feature);
}
