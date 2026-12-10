package com.ojtime.web.myfile.dto;

import lombok.AllArgsConstructor;
import lombok.Data;

/**
 * 配额汇总（136）。
 */
@Data
@AllArgsConstructor
public class UserFileQuotaVO {

    /** 已用字节（未删除文件合计） */
    private long usedBytes;

    /** 配额字节（0 = 不限） */
    private long quotaBytes;
}
