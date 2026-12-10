package com.ojtime.web.paste.dto;

import lombok.Data;

import java.util.List;

/** 云剪贴板后台批量删除请求（157）。 */
@Data
public class AdminPasteBatchDeleteRequest {

    /** 待删除的条目 id 列表（上限 200）。 */
    private List<Long> ids;
}
