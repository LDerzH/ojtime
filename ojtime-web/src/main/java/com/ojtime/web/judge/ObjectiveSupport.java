package com.ojtime.web.judge;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ojtime.judge.objective.ObjectiveJudge;
import org.springframework.stereotype.Component;
import org.yaml.snakeyaml.Yaml;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 客观题辅助解析：标准答案 JSON 与 学生答案 YAML 的结构化解析。
 *
 * <p>judge-core 的 {@link ObjectiveJudge} 只接收结构化 map（保持零外部依赖），
 * 此处负责把存储/提交的文本解析成对应结构，并把标准答案包装为
 * {@link ObjectiveJudge.AnswerDef}。</p>
 *
 * <ul>
 *   <li>标准答案 JSON：{@code {"题号": [标准答案, 分值], ...}}；多选标准答案为
 *       数组 {@code [["A","C"], 4]}。</li>
 *   <li>学生答案 YAML：{@code 题号: 标量} 或 {@code 题号: [..]} 或块标量多行文本；
 *       键统一归一化为字符串（YAML 未加引号的数字键会解析成 Integer）。</li>
 * </ul>
 */
@Component
public class ObjectiveSupport {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final Yaml yaml = new Yaml();

    /**
     * 解析标准答案 JSON。
     *
     * @param json {@code {"题号": [标准答案, 分值], ...}}
     * @return 题号 → AnswerDef（保留 JSON 定义顺序）
     * @throws IllegalArgumentException JSON 非法或格式不对
     */
    public Map<String, ObjectiveJudge.AnswerDef> parseStdAnswers(String json) {
        if (json == null || json.isBlank()) {
            throw new IllegalArgumentException("客观题标准答案不能为空");
        }
        try {
            Map<String, List<Object>> raw = objectMapper.readValue(json, new TypeReference<>() {
            });
            Map<String, ObjectiveJudge.AnswerDef> std = new LinkedHashMap<>();
            for (Map.Entry<String, List<Object>> e : raw.entrySet()) {
                List<Object> pair = e.getValue();
                if (pair == null || pair.size() < 2) {
                    throw new IllegalArgumentException("题号 " + e.getKey() + " 的标准答案格式应为 [标准答案, 分值]");
                }
                Object stdAns = pair.get(0);
                double score = ((Number) pair.get(1)).doubleValue();
                std.put(e.getKey(), new ObjectiveJudge.AnswerDef(stdAns, score));
            }
            if (std.isEmpty()) {
                throw new IllegalArgumentException("客观题标准答案不能为空");
            }
            return std;
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalArgumentException("标准答案 JSON 解析失败: " + e.getMessage(), e);
        }
    }

    /**
     * 解析学生答案 YAML。
     *
     * @param yamlText 形如 {@code 1: B}、{@code 3: [A, C]}、{@code 4: | 多行} 的 YAML 文本
     * @return 题号（字符串）→ 标量或 List
     * @throws IllegalArgumentException YAML 非法或非映射结构
     */
    public Map<String, Object> parseUserAnswer(String yamlText) {
        if (yamlText == null || yamlText.isBlank()) {
            throw new IllegalArgumentException("答案不能为空");
        }
        try {
            Object loaded = yaml.load(yamlText);
            if (loaded == null) {
                return new LinkedHashMap<>();
            }
            if (!(loaded instanceof Map<?, ?> raw)) {
                throw new IllegalArgumentException("答案应为 YAML 映射（题号: 答案）");
            }
            Map<String, Object> normalized = new LinkedHashMap<>();
            for (Map.Entry<?, ?> e : raw.entrySet()) {
                normalized.put(String.valueOf(e.getKey()), e.getValue());
            }
            return normalized;
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalArgumentException("答案 YAML 解析失败: " + e.getMessage(), e);
        }
    }
}
