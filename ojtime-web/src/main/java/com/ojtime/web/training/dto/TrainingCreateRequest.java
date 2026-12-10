package com.ojtime.web.training.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 创建训练题单请求体。
 *
 * <p>problems 里每个 item 通过 problemId 定位题目，
 * sortOrder 可省略（按数组顺序自动赋值）。</p>
 */
@Data
public class TrainingCreateRequest {

    private String title;

    private String description;

    /** 可见范围：public=全体 / clazz=下发班级 / private=仅自己。为空时按 isPublic/clazzId 兼容推导 */
    private String visibility;

    /** 是否全体可见，默认 false（兼容字段，建议改用 visibility） */
    private Boolean isPublic = false;

    /** 下发班级 id（visibility=clazz 时必填） */
    private Long clazzId;

    private List<ProblemItem> problems = new ArrayList<>();

    /**
     * 单个题目。
     */
    @Data
    public static class ProblemItem {

        private Long problemId;

        /** 展示顺序（可省略，按数组顺序） */
        private Integer sortOrder;
    }
}
