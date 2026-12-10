package com.ojtime.web.ladder.dto;

import lombok.Data;

/**
 * 段位档（天梯配色/徽章用）。min 为该档起始分（含），取不超过当前分的最高一档。
 */
@Data
public class LadderTierVO {

    /** 段位名（如 灰 / 绿 / 青 / 蓝 / 紫 / 橙）。 */
    private String name;

    /** 起始分（含）。 */
    private Integer min;

    /** 徽章/配色（十六进制色值）。 */
    private String color;
}
