package com.ojtime.web.aimaker.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.ojtime.web.aimaker.entity.AiMakerMessage;
import org.apache.ibatis.annotations.Mapper;

/** AI 造题消息 Mapper（173）。基础 CRUD 走 MyBatis-Plus。 */
@Mapper
public interface AiMakerMessageMapper extends BaseMapper<AiMakerMessage> {
}
