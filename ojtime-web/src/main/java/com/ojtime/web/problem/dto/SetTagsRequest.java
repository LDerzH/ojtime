package com.ojtime.web.problem.dto;

import lombok.Data;

import java.util.List;

/**
 * 设置题目标签请求体（按 tag id 全量覆盖）。
 */
@Data
public class SetTagsRequest {

    private List<Long> tagIds;
}
