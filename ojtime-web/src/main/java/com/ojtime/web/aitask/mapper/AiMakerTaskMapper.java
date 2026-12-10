package com.ojtime.web.aitask.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.ojtime.web.aitask.entity.AiMakerTask;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * AI 造题任务 Mapper（172）。
 *
 * <p>基础 CRUD 走 MyBatis-Plus；另提供「最近 N 分钟内某用户提交数」用于频次限制。</p>
 */
@Mapper
public interface AiMakerTaskMapper extends BaseMapper<AiMakerTask> {

    /**
     * 某用户自 {@code sinceMinutes} 分钟前到现在提交的任务数（频次限制用）。
     *
     * <p>created_at 为 timestamptz，用 now() 直接比较，避免时区口径问题。</p>
     */
    @Select("""
            SELECT count(*) FROM ai_maker_task
            WHERE user_id = #{userId}
              AND created_at > now() - (#{sinceMinutes} || ' minutes')::interval
            """)
    long countRecent(@Param("userId") Long userId, @Param("sinceMinutes") int sinceMinutes);
}
