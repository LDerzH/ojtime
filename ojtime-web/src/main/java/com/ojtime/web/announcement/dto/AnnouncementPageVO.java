package com.ojtime.web.announcement.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 公告分页列表响应结构。
 */
@Data
public class AnnouncementPageVO {

    private long total;

    private long page;

    private long size;

    private List<AnnouncementVO> items = new ArrayList<>();
}
