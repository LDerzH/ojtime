package com.ojtime.web.sensitive.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.ojtime.web.sensitive.entity.SensitiveWordLog;
import org.apache.ibatis.annotations.Mapper;

/** 敏感词改动留档 Mapper（阶段「敏感词过滤 + 自动禁言」追加）。 */
@Mapper
public interface SensitiveWordLogMapper extends BaseMapper<SensitiveWordLog> {
}
