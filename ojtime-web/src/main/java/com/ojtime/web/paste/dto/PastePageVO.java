package com.ojtime.web.paste.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/** 云剪贴板分页结果（157，我的列表）。 */
@Data
public class PastePageVO {

    private long total;
    private long page;
    private long size;

    private List<PasteListItemVO> items = new ArrayList<>();
}
