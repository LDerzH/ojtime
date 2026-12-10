package com.ojtime.web.sensitive.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.ojtime.web.sensitive.entity.SensitiveHitLog;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/**
 * 敏感词命中日志 Mapper（阶段「敏感词过滤 + 自动禁言」）。
 *
 * <p>统计查询用 {@code @Select} 直出 Map（列别名 = 键），避免额外 DTO 映射。</p>
 */
@Mapper
public interface SensitiveHitLogMapper extends BaseMapper<SensitiveHitLog> {

    /** 命中 Top 词。 */
    @Select("SELECT word AS word, count(*) AS cnt FROM sensitive_hit_log "
            + "WHERE created_at >= #{since} AND word IS NOT NULL "
            + "GROUP BY word ORDER BY cnt DESC LIMIT #{limit}")
    List<Map<String, Object>> topWords(@Param("since") OffsetDateTime since, @Param("limit") int limit);

    /** 命中 Top 用户（带用户名）。 */
    @Select("SELECT h.user_id AS user_id, u.username AS username, count(*) AS cnt "
            + "FROM sensitive_hit_log h LEFT JOIN users u ON u.id = h.user_id "
            + "WHERE h.created_at >= #{since} AND h.user_id IS NOT NULL "
            + "GROUP BY h.user_id, u.username ORDER BY cnt DESC LIMIT #{limit}")
    List<Map<String, Object>> topUsers(@Param("since") OffsetDateTime since, @Param("limit") int limit);

    /** 按天命中趋势。 */
    @Select("SELECT to_char(date_trunc('day', created_at), 'YYYY-MM-DD') AS day, count(*) AS cnt "
            + "FROM sensitive_hit_log WHERE created_at >= #{since} "
            + "GROUP BY day ORDER BY day")
    List<Map<String, Object>> dailyTrend(@Param("since") OffsetDateTime since);

    /** 按级别分布。 */
    @Select("SELECT level AS level, count(*) AS cnt FROM sensitive_hit_log "
            + "WHERE created_at >= #{since} GROUP BY level ORDER BY level")
    List<Map<String, Object>> levelDistribution(@Param("since") OffsetDateTime since);
}
