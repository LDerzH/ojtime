package com.ojtime.web.message.mute.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/** 全用户分页（{@code GET /api/admin/mute/users}）。 */
@Data
public class MuteUserPageVO {

    private long total;

    private long page;

    private long size;

    private List<MuteUserRowVO> items = new ArrayList<>();
}
