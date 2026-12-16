package com.ojtime.web.train;

import com.ojtime.web.ai.teacher.TrainAiClient;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ojtime.web.ai.dto.AiProvider;
import com.ojtime.web.problem.entity.Problem;
import com.ojtime.web.train.dto.TrainDirectionDTO;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * AI 选题：按教师方向 + 候选池，让模型输出「按课次分组的题目列表」（结构化 JSON）。
 *
 * <p>只做「把提示变成结构化结果」；不可用/解析失败由调用方统一回落到规则模式
 * （见 {@link TrainPlanService}）。模型只能从传入的候选池里选，返回结果会被校验。</p>
 */
@Service
public class TrainAiSelectionService {

    /** 送模型的最大候选数（控制提示词体积）。 */
    private static final int PROMPT_CANDIDATE_CAP = 60;

    private static final String SYSTEM_PROMPT =
            "你是信息学奥赛（OI）教练的排课助手。根据给定的知识点方向与可选题目清单，"
                    + "为每一次课挑选合适的题目。只能从给定的候选题目里选，不要编造题目 id。"
                    + "严格只输出一个 JSON 对象，不要输出多余文字、不要用 Markdown 代码块。";

    private final TrainAiClient client;
    private final ObjectMapper objectMapper;

    public TrainAiSelectionService(TrainAiClient client, ObjectMapper objectMapper) {
        this.client = client;
        this.objectMapper = objectMapper;
    }

    /**
     * 生成选题（AI 模式）。
     *
     * @param providers      可用 provider 候选（顺序即优先级，失败自动换下一个）
     * @param direction      方向
     * @param candidates     预筛候选题（已按 难度/id 排序，deleted=false）
     * @param tagNameById    标签 id→名（用于提示词）
     * @param lessonCount    课次数
     * @param perLesson      每课次题量
     * @return 分组结果（seq/title/target/problemIds/insufficient）
     * @throws IllegalStateException 无可用 provider / 全部失败 / 解析失败
     */
    public List<TrainSelectionService.LessonDraft> generate(List<AiProvider> providers,
                                                            TrainDirectionDTO direction,
                                                            List<Problem> candidates,
                                                            List<String> tagNames,
                                                            Map<Long, List<String>> problemTags,
                                                            int lessonCount,
                                                            int perLesson) {
        String intent = direction == null ? null : direction.getIntent();
        return generate(providers, direction, intent, candidates, tagNames, problemTags, lessonCount, perLesson);
    }

    /** 同上，显式传入教师自然语言意向（P4 意向驱动）。 */
    public List<TrainSelectionService.LessonDraft> generate(List<AiProvider> providers,
                                                            TrainDirectionDTO direction,
                                                            String intent,
                                                            List<Problem> candidates,
                                                            List<String> tagNames,
                                                            Map<Long, List<String>> problemTags,
                                                            int lessonCount,
                                                            int perLesson) {
        if (providers == null || providers.isEmpty()) {
            throw new IllegalStateException("无可用的 AI 模型");
        }
        if (candidates == null || candidates.isEmpty()) {
            throw new IllegalStateException("候选题目为空");
        }
        Set<Long> validIds = new HashSet<>();
        for (Problem p : candidates) {
            validIds.add(p.getId());
        }
        String userPrompt = buildPrompt(direction, intent, candidates, tagNames, problemTags, lessonCount, perLesson);

        String lastErr = null;
        for (AiProvider p : providers) {
            try {
                String text = client.chat(p, SYSTEM_PROMPT, userPrompt);
                List<TrainSelectionService.LessonDraft> drafts =
                        parse(text, validIds, lessonCount, perLesson);
                if (drafts.isEmpty()) {
                    throw new IllegalStateException("模型未给出有效题目");
                }
                return drafts;
            } catch (Exception e) {
                lastErr = e.getMessage();
            }
        }
        throw new IllegalStateException("AI 选题失败" + (lastErr == null ? "" : "：" + lastErr));
    }

    // ------------------------------------------------------------------

    private String buildPrompt(TrainDirectionDTO dir, String intent, List<Problem> candidates, List<String> tagNames,
                              Map<Long, List<String>> problemTags, int lessonCount, int perLesson) {
        StringBuilder sb = new StringBuilder();
        sb.append("【教学方向】\n");
        if (intent != null && !intent.isBlank()) {
            sb.append("教师意向（自然语言）：").append(intent.trim()).append("\n");
        }
        sb.append("知识点标签：")
                .append(tagNames == null || tagNames.isEmpty() ? "（不限）" : String.join("、", tagNames))
                .append("\n");
        int min = dir == null || dir.getDifficultyMin() == null ? 1 : dir.getDifficultyMin();
        int max = dir == null || dir.getDifficultyMax() == null ? 10 : dir.getDifficultyMax();
        sb.append("难度区间：").append(min).append(" - ").append(max).append("（1 最易，10 最难）\n");
        if (dir != null && dir.getDescription() != null && !dir.getDescription().isBlank()) {
            sb.append("补充说明：").append(dir.getDescription().trim()).append("\n");
        }
        sb.append("\n【排课要求】共 ").append(Math.max(1, lessonCount)).append(" 次课，每次课约 ")
                .append(Math.max(1, perLesson)).append(" 题。题目由易到难、循序渐进。\n");

        sb.append("\n【可选题目清单】（格式：id | 题号 | 标题 | 难度 | 标签）\n");
        Map<Long, List<String>> tagMap = problemTags == null ? Map.of() : problemTags;
        int cap = Math.min(candidates.size(), PROMPT_CANDIDATE_CAP);
        for (int i = 0; i < cap; i++) {
            Problem p = candidates.get(i);
            sb.append(p.getId()).append(" | ").append(nz(p.getPid())).append(" | ")
                    .append(nz(p.getTitle())).append(" | ")
                    .append(p.getDifficulty() == null ? "-" : p.getDifficulty()).append(" | ")
                    .append(String.join(",", tagMap.getOrDefault(p.getId(), List.of()))).append("\n");
        }

        sb.append("\n【输出格式】严格输出如下 JSON（不要代码块）：\n");
        sb.append("{\"lessons\":[{\"seq\":1,\"title\":\"第1次课 标题\",\"target\":\"本次课目标知识点\",")
                .append("\"problemIds\":[id1,id2]}],\"missing\":[{\"knowledgePath\":\"缺失知识点\",\"difficulty\":5}]}\n");
        sb.append("若候选不足，允许某次课少题或空数组，并在 missing 中说明缺少的知识点/难度。\n");
        return sb.toString();
    }

    private List<TrainSelectionService.LessonDraft> parse(String text, Set<Long> validIds,
                                                          int lessonCount, int perLesson) {
        String json = stripFence(text);
        JsonNode root;
        try {
            root = objectMapper.readTree(json);
        } catch (Exception e) {
            throw new IllegalStateException("模型输出非 JSON");
        }
        JsonNode lessons = root.path("lessons");
        List<TrainSelectionService.LessonDraft> out = new ArrayList<>();
        if (!lessons.isArray()) {
            return out;
        }
        int idx = 0;
        for (JsonNode ln : lessons) {
            if (idx >= Math.max(1, lessonCount)) {
                break;
            }
            TrainSelectionService.LessonDraft d = new TrainSelectionService.LessonDraft();
            d.seq = ln.path("seq").isInt() ? ln.get("seq").asInt() : (idx + 1);
            String title = ln.path("title").asText(null);
            d.title = (title == null || title.isBlank()) ? ("第 " + d.seq + " 次课") : title.trim();
            String target = ln.path("target").asText(null);
            d.target = target == null || target.isBlank() ? null : target.trim();
            List<Long> ids = new ArrayList<>();
            JsonNode arr = ln.path("problemIds");
            if (arr.isArray()) {
                for (JsonNode idn : arr) {
                    if (idn.isNumber()) {
                        long id = idn.asLong();
                        if (validIds.contains(id) && !ids.contains(id)) {
                            ids.add(id);
                        }
                    }
                }
            }
            d.problemIds = ids;
            d.insufficient = ids.size() < Math.max(1, perLesson);
            out.add(d);
            idx++;
        }
        return out;
    }

    private String stripFence(String text) {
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

    private static String nz(String s) {
        return s == null ? "" : s.replace("\n", " ").trim();
    }
}
