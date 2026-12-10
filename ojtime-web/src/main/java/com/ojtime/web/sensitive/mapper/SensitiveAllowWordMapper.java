package com.ojtime.web.sensitive.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.ojtime.web.sensitive.entity.SensitiveAllowWord;
import org.apache.ibatis.annotations.Mapper;

/** 敏感词豁免词 Mapper（阶段「敏感词过滤 + 自动禁言」追加）。 */
@Mapper
public interface SensitiveAllowWordMapper extends BaseMapper<SensitiveAllowWord> {
}
