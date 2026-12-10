package com.ojtime.web.clazz.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 教师批量添加班级成员请求体。
 */
@Data
public class AddMembersRequest {

    private List<Long> userIds = new ArrayList<>();
}
