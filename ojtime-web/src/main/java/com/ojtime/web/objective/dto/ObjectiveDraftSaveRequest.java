package com.ojtime.web.objective.dto;

import java.util.Map;

/**
 * 保存客观题作答草稿请求体（阶段67）。
 *
 * <p>{@code answers} 为题号→答案的映射（单选/填空/下拉/文本为字符串；多选为字符串数组）；
 * 传 null / 空对象表示清空（等价于删除草稿）。</p>
 */
public class ObjectiveDraftSaveRequest {

    private Map<String, Object> answers;

    public Map<String, Object> getAnswers() {
        return answers;
    }

    public void setAnswers(Map<String, Object> answers) {
        this.answers = answers;
    }
}
