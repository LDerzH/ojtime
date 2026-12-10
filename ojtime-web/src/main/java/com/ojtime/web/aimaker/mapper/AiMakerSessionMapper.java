package com.ojtime.web.aimaker.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.ojtime.web.aimaker.entity.AiMakerSession;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * AI 造题会话 Mapper（173）。基础 CRUD 走 MyBatis-Plus；
 * 另提供「最近 N 分钟内某用户新建会话数」用于限流。
 */
@Mapper
public interface AiMakerSessionMapper extends BaseMapper<AiMakerSession> {

    /** 某用户自 {@code sinceMinutes} 分钟前到现在新建的会话数（限流用）。 */
    @Select("""
            SELECT count(*) FROM ai_maker_session
            WHERE user_id = #{userId}
              AND created_at > now() - (#{sinceMinutes} || ' minutes')::interval
            """)
    long countRecent(@Param("userId") Long userId, @Param("sinceMinutes") int sinceMinutes);
}
