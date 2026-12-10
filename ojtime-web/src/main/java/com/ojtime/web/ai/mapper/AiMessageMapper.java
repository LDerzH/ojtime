package com.ojtime.web.ai.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.ojtime.web.ai.entity.AiMessage;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * AI 答疑消息 Mapper。
 */
@Mapper
public interface AiMessageMapper extends BaseMapper<AiMessage> {

    /**
     * 统计「今日」该用户的提问数（role='user'）。
     *
     * <p>以数据库时区为准（生产库为 Asia/Shanghai），当天 00:00 起算。</p>
     */
    @Select("""
            SELECT count(*)
            FROM ai_message
            WHERE user_id = #{userId}
              AND role = 'user'
              AND created_at >= date_trunc('day', now())
            """)
    long countTodayUserMessages(@Param("userId") Long userId);
}
