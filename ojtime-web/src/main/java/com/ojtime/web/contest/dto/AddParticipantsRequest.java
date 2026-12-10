package com.ojtime.web.contest.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 批量添加参与者请求体。
 */
@Data
public class AddParticipantsRequest {

    private List<Long> userIds = new ArrayList<>();
}
