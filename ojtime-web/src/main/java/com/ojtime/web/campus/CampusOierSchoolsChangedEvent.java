package com.ojtime.web.campus;

/**
 * 校区 OIerDb 匹配校名或启用状态变更事件，用于触发 OierAwardLookup 立即刷新。
 */
public record CampusOierSchoolsChangedEvent(Long campusId) {}
