package com.ojtime.web.problem;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 标签「维度」白名单（旧标签分类 {@code basic/algorithm/...} 已被规范标签库替换）。
 *
 * <p>「整体替换」后标签维度固定为 4 个：knowledge / source / type / year
 * （difficulty 维度不入库，继续用 {@code problem.difficulty}）。顺序即前端展示顺序。</p>
 */
public final class TagCategories {

    private TagCategories() {
    }

    /** 值 → 中文名（LinkedHashMap 保持展示顺序）。 */
    private static final Map<String, String> LABELS = new LinkedHashMap<>();

    static {
        LABELS.put("knowledge", "知识点");
        LABELS.put("source", "来源 / 赛事");
        LABELS.put("type", "题型");
        LABELS.put("year", "年份");
    }

    /** 全部合法维度值。 */
    public static final List<String> VALUES = List.copyOf(LABELS.keySet());

    /** 是否为合法维度值。null 视为合法（未指定）。 */
    public static boolean isValid(String dimension) {
        return dimension == null || dimension.isEmpty() || LABELS.containsKey(dimension);
    }

    /** 维度值 → 中文名；未知返回原值。 */
    public static String label(String dimension) {
        return LABELS.getOrDefault(dimension, dimension);
    }

    /** 全部维度（值 + 中文名），供接口输出。 */
    public static Map<String, String> all() {
        return new LinkedHashMap<>(LABELS);
    }
}
