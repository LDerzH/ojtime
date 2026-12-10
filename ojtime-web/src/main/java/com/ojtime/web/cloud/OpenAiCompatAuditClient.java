package com.ojtime.web.cloud;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * OpenAI 兼容的内容审核客户端（主方案）。
 *
 * <p>走标准 {@code POST {baseUrl}/chat/completions}，让模型返回 JSON：
 * {@code {"risky":true/false,"label":"...","reason":"..."}}。</p>
 *
 * <p><b>失败模式：fail-open</b>。任何异常都返回 {@code ok=false}，
 * 由上层 {@link AuditDispatcher} 决定是否切备用方案。</p>
 */
@Component
public class OpenAiCompatAuditClient {

    private static final Logger log = LoggerFactory.getLogger(OpenAiCompatAuditClient.class);

    /** 系统提示词：要求模型严格输出 JSON。 */
    private static final String SYSTEM_PROMPT = """
            你是内容审核助手。判断用户发布的内容是否违反社区规范。
            违规类型包括：辱骂脏话、色情低俗、广告引流、政治敏感、人身攻击、恶意刷屏。
            注意：正常的学术讨论、题目讨论、代码讨论不算违规，即便出现个别语气词。
            只输出 JSON，不要任何额外解释，格式：
            {"risky": true 或 false, "label": "违规类型或none", "reason": "一句话理由"}
            """;

    private final ObjectMapper objectMapper;

    public OpenAiCompatAuditClient(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    /** 审核结果（与阿里云客户端结构一致，便于上层统一处理）。 */
    public record Result(boolean ok, boolean risky, String label, int confidence, String errorCode) {
        public static Result pass() {
            return new Result(true, false, null, 0, null);
        }

        public static Result hit(String label, int confidence) {
            return new Result(true, true, label, confidence, null);
        }

        public static Result fail(String code) {
            return new Result(false, false, null, 0, code == null ? "ERROR" : code);
        }
    }

    /**
     * 送审。
     *
     * @param baseUrl   如 https://ark.cn-beijing.volces.com/api/v3
     * @param apiKey    Bearer
     * @param model     模型名
     * @param timeoutMs 超时
     * @param text      待审文本
     */
    public Result audit(String baseUrl, String apiKey, String model, int timeoutMs, String text) {
        if (baseUrl == null || baseUrl.isBlank() || apiKey == null || apiKey.isBlank()
                || model == null || model.isBlank()) {
            return Result.fail("NOT_CONFIGURED");
        }
        if (text == null || text.isBlank()) {
            return Result.pass();
        }
        try {
            SimpleClientHttpRequestFactory f = new SimpleClientHttpRequestFactory();
            f.setConnectTimeout(Duration.ofMillis(timeoutMs));
            f.setReadTimeout(Duration.ofMillis(timeoutMs));
            RestClient client = RestClient.builder().requestFactory(f).build();

            List<Map<String, Object>> messages = new ArrayList<>();
            messages.add(Map.of("role", "system", "content", SYSTEM_PROMPT));
            messages.add(Map.of("role", "user", "content", text));

            Map<String, Object> body = new LinkedHashMap<>();
            body.put("model", model);
            body.put("messages", messages);
            body.put("temperature", 0);
            body.put("max_tokens", 200);

            String url = baseUrl.endsWith("/")
                    ? baseUrl + "chat/completions"
                    : baseUrl + "/chat/completions";

            String resp = client.post()
                    .uri(url)
                    .header("Authorization", "Bearer " + apiKey)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(String.class);

            return parse(resp);
        } catch (Exception e) {
            log.warn("主方案审核调用失败: {}", e.toString());
            return Result.fail(shortError(e));
        }
    }

    /** 解析模型返回的 JSON。 */
    private Result parse(String resp) {
        try {
            JsonNode root = objectMapper.readTree(resp);
            JsonNode choices = root.path("choices");
            if (!choices.isArray() || choices.isEmpty()) {
                return Result.fail("NO_CHOICE");
            }
            String content = choices.get(0).path("message").path("content").asText("");
            // 容错：模型可能包 ```json ``` 或带前后文字，提取第一个 { ... }
            int s = content.indexOf('{');
            int e = content.lastIndexOf('}');
            if (s < 0 || e <= s) {
                return Result.fail("BAD_OUTPUT");
            }
            JsonNode j = objectMapper.readTree(content.substring(s, e + 1));
            boolean risky = j.path("risky").asBoolean(false);
            if (risky) {
                String label = j.path("label").asText("violation");
                return Result.hit(label, 85);
            }
            return Result.pass();
        } catch (Exception e) {
            log.warn("主方案审核响应解析失败: {}", e.toString());
            return Result.fail("PARSE_ERROR");
        }
    }

    private static String shortError(Exception e) {
        String m = e.getClass().getSimpleName();
        return m.length() > 40 ? m.substring(0, 40) : m;
    }
}
