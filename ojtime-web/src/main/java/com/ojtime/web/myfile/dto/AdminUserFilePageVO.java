package com.ojtime.web.myfile.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 管理端用户文件分页（137），含顶部汇总（总文件数 = {@code total}、总占用 = {@code totalBytes}）。
 */
@Data
public class AdminUserFilePageVO {

    private long total;

    private long page;

    private long size;

    /** 当前筛选条件下所有文件占用字节合计（非仅当前页） */
    private long totalBytes;

    private List<AdminUserFileVO> items = new ArrayList<>();
}
