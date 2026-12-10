package com.ojtime.web.plan.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/** 批量标注请求（单事务、全成功才提交）。 */
@Data
public class ProblemKpBatchRequest {

    private List<Item> items = new ArrayList<>();

    @Data
    public static class Item {
        private Long problemId;
        private Long kpId;
        private String level;
    }
}
