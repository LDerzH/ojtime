package com.ojtime.web.myfile.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 「我的文件」分页结果（136），含配额汇总，前端一次拿到列表 + 进度条数据。
 */
@Data
public class UserFilePageVO {

    private long total;
    private long page;
    private long size;

    /** 已用字节（未删除文件合计） */
    private long usedBytes;

    /** 配额字节（0 = 不限） */
    private long quotaBytes;

    private List<UserFileVO> items = new ArrayList<>();
}
