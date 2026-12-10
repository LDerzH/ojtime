package com.ojtime.web.realname.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 待审实名分页 VO（阶段49）。
 */
@Data
public class RealnamePendingPageVO {

    private long total;

    private long page;

    private long size;

    private List<RealnamePendingItemVO> items = new ArrayList<>();
}
