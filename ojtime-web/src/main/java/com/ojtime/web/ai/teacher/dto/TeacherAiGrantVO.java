package com.ojtime.web.ai.teacher.dto;

import lombok.Data;

import java.time.OffsetDateTime;

/** 站点 AI 授权条目 / 候选教师。 */
@Data
public class TeacherAiGrantVO {
    private Long userId;
    private String username;
    private String realname;
    private Boolean granted;
    private OffsetDateTime grantedAt;
    private Long grantedBy;
}
