package com.ojtime.web.clazz.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.ojtime.web.clazz.entity.ClazzFeature;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;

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
}
