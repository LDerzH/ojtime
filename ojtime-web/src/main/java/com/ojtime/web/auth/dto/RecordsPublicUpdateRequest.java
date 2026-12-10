package com.ojtime.web.auth.dto;

import lombok.Data;

/**
 * 修改「提交记录公开」请求体（172 · PUT /api/auth/records-public）。
 */
@Data
public class RecordsPublicUpdateRequest {

    /** true=提交记录对所有人可见（默认）；false=仅本人+教师/管理员可见 */
    private Boolean recordsPublic;
}
