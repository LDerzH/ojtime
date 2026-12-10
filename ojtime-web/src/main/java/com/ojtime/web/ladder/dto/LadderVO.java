package com.ojtime.web.ladder.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 天梯榜 VO（分页）。
 */
@Data
public class LadderVO {

    private long total;

    private long page;

    private long size;

    /** 生成时间（ISO 字符串）。 */
    private String generatedAt;

    /** 段位档配置（供前端图例与徽章配色）。 */
    private List<LadderTierVO> tiers = new ArrayList<>();

    /** 「这分怎么算的」说明文案。 */
    private String note;

    private List<LadderRowVO> rows = new ArrayList<>();
}
