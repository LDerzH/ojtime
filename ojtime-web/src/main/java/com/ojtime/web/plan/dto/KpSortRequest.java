package com.ojtime.web.plan.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/** 批量排序号调整请求。 */
@Data
public class KpSortRequest {

    private List<Item> items = new ArrayList<>();

    @Data
    public static class Item {
        private Long id;
        private Integer sortOrder;
    }
}
