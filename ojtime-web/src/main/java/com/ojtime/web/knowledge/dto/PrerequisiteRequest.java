package com.ojtime.web.knowledge.dto;

import lombok.Data;

/**
 * 知识点前置关系请求。
 */
@Data
public class PrerequisiteRequest {

    /** 后继知识点（被依赖方）。 */
    private Long tagId;
    /** 先修知识点。 */
    private Long prerequisiteTagId;
}
