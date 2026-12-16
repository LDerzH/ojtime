package com.ojtime.web.ai.teacher;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ojtime.web.ai.dto.AiProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 训练模块的「显式 provider」调用器：用<b>教师个人 AI 配置</b>做一次 OpenAI 兼容
 * {@code /chat/completions} 调用。
 *
 * <p>为什么要单独一个：站上既有 {@code ai.provider.AiProvider} 只读站点共享
 * {@code ai.providers}，无法携带「按教师」的 baseUrl/apiKey/model。本类与之同构，
 * 但接受显式配置。站点共享模式仍复用 {@code ai.provider.AiProvider#generate}。</p>
 *
 * <p><b>安全</b>：apiKey 仅用于请求头，绝不落日志/返回；错误只回传状态码，不回传上游报文。</p>
 */
@Component
public class TrainAiClient {

    private static final Logger log = LoggerFactory.getLogger(TrainAiClient.class);

    private final ObjectMapper objectMapper;

    public TrainAiClient(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    /** 用显式配置调用一次，返回模型文本；失败抛 {@link IllegalStateException}。 */
    public String chat(AiProvider cfg, String systemPrompt, String userPrompt) {
        if (cfg == null || !cfg.usable()) {
            throw new IllegalStateException("AI 配置不完整");
        }
        List<Map<String, String>> messages = new ArrayList<>();
        if (systemPrompt != null && !systemPrompt.isBlank()) {
            messages.add(msg("system", systemPrompt));
        }
        messages.add(msg("user", userPrompt == null ? "" : userPrompt));

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", cfg.getModel());
        body.put("messages", messages);
        body.put("stream", false);
        body.put("temperature", 0.2);

        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(8));
        factory.setReadTimeout(Duration.ofSeconds(60));
        RestClient client = RestClient.builder().requestFactory(factory).build();

        String resp;
        try {
            resp = client.post()
                    .uri(chatCompletionsUrl(cfg.getBaseUrl()))
                    .contentType(MediaType.APPLICATION_JSON)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + cfg.getApiKey())
                    .body(body)
                    .retrieve()
                    .body(String.class);
        } catch (RestClientResponseException e) {
            throw new IllegalStateException("AI 返回 HTTP " + e.getStatusCode().value());
        } catch (ResourceAccessException e) {
            throw new IllegalStateException("AI 连接失败/超时");
        } catch (Exception e) {
            throw new IllegalStateException("AI 调用失败");
        }
        if (resp == null || resp.isBlank()) {
            throw new IllegalStateException("AI 返回内容为空");
        }
        try {
            JsonNode root = objectMapper.readTree(resp);
            JsonNode content = root.path("choices").path(0).path("message").path("content");
            if (content.isMissingNode() || content.isNull() || content.asText().isBlank()) {
                throw new IllegalStateException("AI 返回内容为空");
            }
            return content.asText();
        } catch (IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            log.warn("AI 响应解析失败");
            throw new IllegalStateException("AI 响应解析失败");
        }
    }

    private String chatCompletionsUrl(String baseUrl) {
        String b = baseUrl == null ? "" : baseUrl.trim();
        while (b.endsWith("/")) {
            b = b.substring(0, b.length() - 1);
        }
        if (b.endsWith("/chat/completions")) {
            return b;
        }
        return b + "/chat/completions";
    }

    private Map<String, String> msg(String role, String content) {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("role", role);
        m.put("content", content);
        return m;
    }
}
