package com.ojtime.web.knowledge.dto;

import lombok.Data;

import java.util.List;

/**
 * 批量重标难度请求（管理员）。逐条显式指定，不做机器换算。
 */
@Data
public class RelevelRequest {

    private List<RelevelItem> items;

    @Data
    public static class RelevelItem {
        private Long problemId;
        /** 目标难度 1–10。 */
        private Integer difficulty;
    }
}
