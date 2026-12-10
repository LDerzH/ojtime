package com.ojtime.web.objective.dto;

import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 客观题作答草稿视图（阶段67）。
 *
 * <p>无草稿时 {@code answers} 为空对象、{@code updatedAt} 为 null（前端据此判断「无草稿」）。</p>
 */
public class ObjectiveDraftVO {

    /** 题号 → 答案（单选/填空/下拉/文本为字符串；多选为字符串数组） */
    private Map<String, Object> answers = new LinkedHashMap<>();

    /** 最近保存时间；无草稿为 null */
    private OffsetDateTime updatedAt;

    public Map<String, Object> getAnswers() {
        return answers;
    }

    public void setAnswers(Map<String, Object> answers) {
        this.answers = answers == null ? new LinkedHashMap<>() : answers;
    }

    public OffsetDateTime getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(OffsetDateTime updatedAt) {
        this.updatedAt = updatedAt;
    }
}
