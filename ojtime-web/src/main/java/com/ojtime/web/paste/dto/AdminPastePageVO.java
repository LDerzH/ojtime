package com.ojtime.web.paste.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/** 云剪贴板后台管理分页结果（157）。 */
@Data
public class AdminPastePageVO {

    private long total;
    private long page;
    private long size;

    private List<AdminPasteListItemVO> items = new ArrayList<>();
}
