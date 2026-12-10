package com.ojtime.web.message.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.ojtime.web.message.entity.UserMute;
import org.apache.ibatis.annotations.Mapper;

/**
 * 禁言记录 Mapper（阶段99）。
 *
 * <p>仅需基础 CRUD，查询统一用 MyBatis-Plus Wrapper；软删状态由 {@code active} 列表达
 * （不做物理删除，保留操作留痕）。</p>
 */
@Mapper
public interface UserMuteMapper extends BaseMapper<UserMute> {
}
