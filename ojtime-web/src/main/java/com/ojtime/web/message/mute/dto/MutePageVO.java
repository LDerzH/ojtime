package com.ojtime.web.message.mute.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/** 禁言记录分页（{@code GET /api/admin/mute/list}）。 */
@Data
public class MutePageVO {

    private long total;

    private long page;

    private long size;

    private List<MuteRowVO> items = new ArrayList<>();
}
