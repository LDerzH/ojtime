package com.ojtime.web.train;

import com.ojtime.web.ai.teacher.TrainAiClient;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ojtime.web.ai.dto.AiProvider;
import com.ojtime.web.train.dto.TrainIntentAnalysisVO;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 意向驱动选题（P4）：AI 先理解教师的一段自然语言意向，解析出知识点 / 难度范围 / 选题方向。
 *
 * <p>结果再由调用方映射到本站标签、预筛候选池，最后交给 {@link TrainAiSelectionService} 选题。
 * 标签不再作为前置条件：意向为空时才退回「按教师已填标签/难度」。</p>
 */
@Service
public class TrainAiIntentService {

    /** 提示词标记（供回归 mock 分派；不影响真实模型）。 */
    private static final String MARKER = "OJTIME_TRAIN_INTENT";

    private static final String SYSTEM_PROMPT =
            "你是信息学奥赛（OI）教练的备课助手。根据教师的一段自然语言教学意向，"
                    + "分析出这次训练要覆盖的知识点、合适的难度范围与选题方向。"
                    + "严格只输出一个 JSON 对象，不要输出多余文字、不要用 Markdown 代码块。";

    private final TrainAiClient client;
    private final ObjectMapper objectMapper;

    public TrainAiIntentService(TrainAiClient client, ObjectMapper objectMapper) {
        this.client = client;
        this.objectMapper = objectMapper;
    }

    /** 解析教师意向；失败抛 {@link IllegalStateException}（由调用方交教师显式确认）。 */
    public TrainIntentAnalysisVO analyze(List<AiProvider> providers, String intent) {
        if (providers == null || providers.isEmpty()) {
            throw new IllegalStateException("无可用的 AI 模型");
        }
        if (intent == null || intent.isBlank()) {
            throw new IllegalStateException("意向文本为空");
        }
        String prompt = buildPrompt(intent);
        String lastErr = null;
        for (AiProvider p : providers) {
            try {
                String text = client.chat(p, SYSTEM_PROMPT, prompt);
                TrainIntentAnalysisVO vo = parse(text);
                if (vo == null || (vo.getKnowledgePoints().isEmpty()
                        && vo.getDifficultyMin() == null && vo.getDifficultyMax() == null)) {
                    throw new IllegalStateException("模型未给出有效解析");
                }
                return vo;
            } catch (Exception e) {
                lastErr = e.getMessage();
            }
        }
        throw new IllegalStateException("AI 意向解析失败" + (lastErr == null ? "" : "：" + lastErr));
    }

    private String buildPrompt(String intent) {
        StringBuilder sb = new StringBuilder();
        sb.append(MARKER).append("\n");
        sb.append("【教师意向】\n").append(intent.trim()).append("\n\n");
        sb.append("【难度刻度】1 最易，10 最难。\n");
        sb.append("【输出格式】严格输出如下 JSON（不要代码块）：\n");
        sb.append("{\"knowledgePoints\":[\"二分\",\"搜索\"],\"difficultyMin\":4,\"difficultyMax\":7,")
                .append("\"summary\":\"这次训练的方向一句话说明\"}\n");
        return sb.toString();
    }

    private TrainIntentAnalysisVO parse(String text) {
        String json = stripFence(text);
        JsonNode root;
        try {
            root = objectMapper.readTree(json);
        } catch (Exception e) {
            throw new IllegalStateException("模型输出非 JSON");
        }
        TrainIntentAnalysisVO vo = new TrainIntentAnalysisVO();
        Set<String> kps = new LinkedHashSet<>();
        JsonNode arr = root.path("knowledgePoints");
        if (arr.isArray()) {
            for (JsonNode n : arr) {
                String s = n.asText(null);
                if (s != null && !s.isBlank()) {
                    kps.add(s.trim());
                }
            }
        }
        vo.setKnowledgePoints(new ArrayList<>(kps));
        vo.setDifficultyMin(intOrNull(root.path("difficultyMin")));
        vo.setDifficultyMax(intOrNull(root.path("difficultyMax")));
        String summary = root.path("summary").asText(null);
        vo.setSummary(summary == null || summary.isBlank() ? null : summary.trim());
        return vo;
    }

    private static Integer intOrNull(JsonNode n) {
        if (n == null || n.isMissingNode() || n.isNull()) {
            return null;
        }
        if (n.isNumber()) {
            int v = n.asInt();
            return v < 1 ? 1 : Math.min(v, 10);
        }
        if (n.isTextual()) {
            try {
                int v = Integer.parseInt(n.asText().trim());
                return v < 1 ? 1 : Math.min(v, 10);
            } catch (Exception ignored) {
                return null;
            }
        }
        return null;
    }

    private static String stripFence(String text) {
        if (text == null) {
            return "";
        }
        String s = text.trim();
        if (s.startsWith("```")) {
            int nl = s.indexOf('\n');
            if (nl >= 0) {
                s = s.substring(nl + 1);
            }
            if (s.endsWith("```")) {
                s = s.substring(0, s.length() - 3);
            }
            s = s.trim();
        }
        return s;
    }
}
