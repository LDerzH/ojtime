package com.ojtime.web.discussion.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 讨论分页列表响应结构。
 */
@Data
public class DiscussionPageVO {

    private long total;

    private long page;

    private long size;

    private List<DiscussionListItemVO> items = new ArrayList<>();
}
