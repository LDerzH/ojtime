package com.ojtime.web.antiai.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/** AI 作弊通报确认分页 VO。 */
@Data
public class AntiAiBroadcastPageVO {

    private long total;
    private long page;
    private long size;

    private List<AntiAiBroadcastVO> items = new ArrayList<>();
}
