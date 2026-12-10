package com.ojtime.web.knowledge.dto;

import lombok.Data;

/**
 * 难度分布计数行（Mapper 聚合结果）。
 */
@Data
public class DifficultyCountRow {

    /** 难度值（1–10；null 表示未定级）。 */
    private Integer difficulty;

    /** 题数。 */
    private Long cnt;
}
