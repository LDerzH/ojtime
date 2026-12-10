package com.ojtime.web.file.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 管理端文件分页（135）。
 */
@Data
public class FileObjectPageVO {

    private long total;

    private long page;

    private long size;

    private List<FileObjectAdminVO> items = new ArrayList<>();
}
