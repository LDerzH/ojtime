package com.ojtime.web.audit.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.ojtime.web.audit.entity.AuditAlert;
import org.apache.ibatis.annotations.Mapper;

/**
 * 审计告警 Mapper（阶段100）。
 */
@Mapper
public interface AuditAlertMapper extends BaseMapper<AuditAlert> {
}
