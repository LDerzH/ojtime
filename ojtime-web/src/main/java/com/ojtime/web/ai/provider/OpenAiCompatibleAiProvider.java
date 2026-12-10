package com.ojtime.web.ai.provider;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ojtime.web.ai.task.AiTaskSettings;
import com.ojtime.web.setting.AiProviderSettings;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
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
 * OpenAI 兼容 AI 提供方（阶段24 已有能力的抽层复用）。
 *
 * <p>读取既有 {@code ai.providers} 有序列表（{@link AiProviderSettings}），
 * 按顺序调用 {@code /chat/completions}，某个失败/超时 → 自动 failover 到下一个。
 * 支持<b>任务级路由</b>（{@link AiTaskSettings#taskRouting()}）：可把某类任务
 * （如高频的 CODE_DIAGNOSE）优先指到站上本地模型、低频高质的（HINT_DRAFT）指到云 API。</p>
 *
 * <p><b>安全</b>：apiKey 仅用于请求头，绝不落日志/返回。响应体不回传上游原文。</p>
 */
@Component
@ConditionalOnProperty(prefix = "ojtime.ai", name = "provider", havingValue = "openai-compatible",
        matchIfMissing = true)
public class OpenAiCompatibleAiProvider implements AiProvider {

    private static final Logger log = LoggerFactory.getLogger(OpenAiCompatibleAiProvider.class);

    private final AiProviderSettings providerSettings;
    private final AiTaskSettings taskSettings;
    private final ObjectMapper objectMapper;

    public OpenAiCompatibleAiProvider(AiProviderSettings providerSettings,
                                      AiTaskSettings taskSettings,
                                      ObjectMapper objectMapper) {
        this.providerSettings = providerSettings;
        this.taskSettings = taskSettings;
        this.objectMapper = objectMapper;
    }

    @Override
    public String kind() {
        return "openai-compatible";
    }

    @Override
    public boolean available() {
        return !usable().isEmpty();
    }

    @Override
    public AiGeneration generate(String taskType, String systemPrompt, String userPrompt) {
        List<com.ojtime.web.ai.dto.AiProvider> candidates = candidates(taskType);
        if (candidates.isEmpty()) {
            throw new AiProviderException("未配置可用的大模型");
        }
        List<String> tried = new ArrayList<>();
        String lastErr = null;
        for (com.ojtime.web.ai.dto.AiProvider p : candidates) {
            tried.add(p.getName());
            try {
                String text = callUpstream(p, systemPrompt, userPrompt);
                return AiGeneration.ok(text, p.getName(), p.getModel());
            } catch (Exception e) {
                lastErr = e.getMessage();
                log.warn("AI provider 调用失败 name={} task={} err={}", p.getName(), taskType, lastErr);
            }
        }
        throw new AiProviderException("所有 AI 模型均不可用（已尝试：" + String.join("、", tried) + "）"
                + (lastErr == null ? "" : "，最后错误：" + lastErr));
    }

    // ------------------------------------------------------------------
    // 内部
    // ------------------------------------------------------------------

    /** 启用且完整的 provider（保持配置顺序 = 优先级）。 */
    private List<com.ojtime.web.ai.dto.AiProvider> usable() {
        List<com.ojtime.web.ai.dto.AiProvider> out = new ArrayList<>();
        for (com.ojtime.web.ai.dto.AiProvider p : providerSettings.providers()) {
            if (p != null && p.usable()) {
                out.add(p);
            }
        }
        return out;
    }

    /** 候选项：若任务路由指定了 provider 名，把它提到最前，其余按原顺序兜底。 */
    private List<com.ojtime.web.ai.dto.AiProvider> candidates(String taskType) {
        List<com.ojtime.web.ai.dto.AiProvider> all = usable();
        String want = taskSettings.routedProvider(taskType);
        if (want == null || want.isBlank() || all.size() <= 1) {
            return all;
        }
        List<com.ojtime.web.ai.dto.AiProvider> out = new ArrayList<>();
        for (com.ojtime.web.ai.dto.AiProvider p : all) {
            if (want.equals(p.getName())) {
                out.add(p);
            }
        }
        for (com.ojtime.web.ai.dto.AiProvider p : all) {
            if (!want.equals(p.getName())) {
                out.add(p);
            }
        }
        return out;
    }

    /** 调用单个 provider（OpenAI 兼容 /chat/completions）。失败抛 {@link AiProviderException}。 */
    private String callUpstream(com.ojtime.web.ai.dto.AiProvider provider,
                                String systemPrompt, String userPrompt) {
        String url = chatCompletionsUrl(provider.getBaseUrl());

        List<Map<String, String>> messages = new ArrayList<>();
        if (systemPrompt != null && !systemPrompt.isBlank()) {
            messages.add(msg("system", systemPrompt));
        }
        messages.add(msg("user", userPrompt == null ? "" : userPrompt));

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", provider.getModel());
        body.put("messages", messages);
        body.put("stream", false);

        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(8));
        factory.setReadTimeout(Duration.ofSeconds(60));
        RestClient client = RestClient.builder().requestFactory(factory).build();

        String resp;
        try {
            resp = client.post()
                    .uri(url)
                    .contentType(MediaType.APPLICATION_JSON)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + provider.getApiKey())
                    .body(body)
                    .retrieve()
                    .body(String.class);
        } catch (RestClientResponseException e) {
            throw new AiProviderException("HTTP " + e.getStatusCode().value());
        } catch (ResourceAccessException e) {
            throw new AiProviderException("连接失败/超时");
        } catch (Exception e) {
            throw new AiProviderException("调用失败");
        }

        if (resp == null || resp.isBlank()) {
            throw new AiProviderException("返回内容为空");
        }
        try {
            JsonNode root = objectMapper.readTree(resp);
            JsonNode content = root.path("choices").path(0).path("message").path("content");
            if (content.isMissingNode() || content.isNull() || content.asText().isBlank()) {
                throw new AiProviderException("返回内容为空");
            }
            return content.asText();
        } catch (AiProviderException e) {
            throw e;
        } catch (Exception e) {
            throw new AiProviderException("解析响应失败");
        }
    }

    /** base 规范化：去掉末尾 /，必要时补 /chat/completions。 */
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
