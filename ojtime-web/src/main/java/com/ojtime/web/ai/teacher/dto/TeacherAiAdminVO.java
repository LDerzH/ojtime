package com.ojtime.web.ai.teacher.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/** 管理端授权页数据。 */
@Data
public class TeacherAiAdminVO {
    private List<TeacherAiGrantVO> grants = new ArrayList<>();
    private List<TeacherAiGrantVO> candidates = new ArrayList<>();
}
