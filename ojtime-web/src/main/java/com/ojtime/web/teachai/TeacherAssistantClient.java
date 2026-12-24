package com.ojtime.web.teachai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ojtime.web.ai.dto.AiProvider;
import com.ojtime.web.common.BadGatewayException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.BiConsumer;

/**
 * 教师 AI 学情助手的上游客户端（OpenAI 兼容 {@code /chat/completions}，流式）。
 *
 * <p>与面向学生的 {@code AiService.streamUpstream} 相比多了两项能力：
 * 请求可携带 {@code tools}（function calling），流式分片里能累积
 * {@code delta.tool_calls}。现有 {@code OpenAiCompatibleAiProvider} 只做纯文本，
 * 不能改（被学生答疑/造题等功能共用），因此教师助手单独放这一个精简客户端。</p>
 *
 * <p><b>安全</b>：apiKey 只在请求头里使用，不写入日志、不返回给调用方。</p>
 */
@Component
public class TeacherAssistantClient {

    private static final Logger log = LoggerFactory.getLogger(TeacherAssistantClient.class);

    /** 单次上游调用的输出上限（推理模型的思考过程也占 token，4096 对带思考的长报告偏小）。 */
    public static final int MAX_TOKENS = 16384;

    /** 上游若拒绝当前 max_tokens（HTTP 400），依次降级重试的取值。 */
    private static final int[] MAX_TOKENS_STEPS = {16384, 8192, 4096};

    private final ObjectMapper objectMapper;

    public TeacherAssistantClient(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    /** 上游返回的一个工具调用请求。 */
    public record ToolCallRequest(String id, String name, String arguments) {
    }

    /** 一轮上游调用的结果：正文 + 思考过程 + 工具调用列表 + 结束原因。 */
    public record RoundResult(String content, String reasoning,
                              List<ToolCallRequest> toolCalls, String finishReason) {
    }

    /** 上游返回非 2xx 状态码（用于上层判断「模型不支持 tools」并降级）。 */
    public static class UpstreamHttpException extends RuntimeException {
        private final int status;
        private final String body;

        UpstreamHttpException(int status, String body) {
            super("HTTP " + status);
            this.status = status;
            this.body = body == null ? "" : body;
        }

        public int status() {
            return status;
        }

        public String body() {
            return body;
        }
    }

    /**
     * 流式调用单个 provider。
     *
     * @param provider 模型配置（baseUrl / model / apiKey）
     * @param messages OpenAI 格式的 messages（system / user / assistant / tool）
     * @param tools    工具定义；null 或空 = 不带工具（纯文本模式）
     * @param onDelta  增量回调：kind = content | reasoning
     */
    public RoundResult stream(AiProvider provider, List<Map<String, Object>> messages,
                              List<Map<String, Object>> tools,
                              BiConsumer<String, String> onDelta) {
        UpstreamHttpException last = null;
        for (int i = 0; i < MAX_TOKENS_STEPS.length; i++) {
            try {
                return streamOnce(provider, messages, tools, onDelta, MAX_TOKENS_STEPS[i]);
            } catch (UpstreamHttpException e) {
                // 只有「尚未开始流式输出」的 400（参数被拒）才安全重试，不会重复回调增量
                if (i + 1 < MAX_TOKENS_STEPS.length && e.status() == 400 && looksLikeMaxTokensError(e.body())) {
                    last = e;
                    log.info("教师助手：上游拒绝 max_tokens={}，降级为 {} 重试",
                            MAX_TOKENS_STEPS[i], MAX_TOKENS_STEPS[i + 1]);
                    continue;
                }
                throw e;
            }
        }
        throw last == null ? new BadGatewayException("调用失败") : last;
    }

    private static boolean looksLikeMaxTokensError(String body) {
        String b = body == null ? "" : body.toLowerCase();
        return b.contains("max_tokens") || b.contains("max tokens") || b.contains("max_output")
                || b.contains("maximum") || b.contains("too large") || b.contains("exceeds");
    }

    private RoundResult streamOnce(AiProvider provider, List<Map<String, Object>> messages,
                                   List<Map<String, Object>> tools,
                                   BiConsumer<String, String> onDelta, int maxTokens) {
        String url = chatCompletionsUrl(provider.getBaseUrl());

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", provider.getModel());
        body.put("messages", messages);
        body.put("stream", true);
        body.put("max_tokens", maxTokens);
        if (tools != null && !tools.isEmpty()) {
            body.put("tools", tools);
            body.put("tool_choice", "auto");
        }

        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(8));
        factory.setReadTimeout(Duration.ofSeconds(150));
        RestClient client = RestClient.builder().requestFactory(factory).build();

        final int[] httpStatus = {0};
        final String[] errBody = {""};
        final String[] streamError = {null};
        final StringBuilder content = new StringBuilder();
        final StringBuilder reasoning = new StringBuilder();
        final String[] finishReason = {null};
        final TreeMap<Integer, ToolCallAcc> toolAcc = new TreeMap<>();
        final boolean[] gotAnything = {false};

        try {
            client.post()
                    .uri(url)
                    .contentType(MediaType.APPLICATION_JSON)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + provider.getApiKey())
                    .body(body)
                    .exchange((request, response) -> {
                        httpStatus[0] = response.getStatusCode().value();
                        if (!response.getStatusCode().is2xxSuccessful()) {
                            errBody[0] = readBounded(response.getBody());
                            return null;
                        }
                        try (BufferedReader reader = new BufferedReader(
                                new InputStreamReader(response.getBody(), StandardCharsets.UTF_8))) {
                            String line;
                            while ((line = reader.readLine()) != null) {
                                if (line.isBlank() || !line.startsWith("data:")) {
                                    continue;
                                }
                                String data = line.substring(5).trim();
                                if ("[DONE]".equals(data)) {
                                    break;
                                }
                                JsonNode node;
                                try {
                                    node = objectMapper.readTree(data);
                                } catch (Exception ignore) {
                                    // 单个分片解析失败不影响整体
                                    continue;
                                }
                                if (node.has("error") && !node.path("error").isNull()) {
                                    streamError[0] = errorText(node.path("error"));
                                    break;
                                }
                                JsonNode choices = node.path("choices");
                                if (!choices.isArray() || choices.isEmpty()) {
                                    continue;
                                }
                                JsonNode choice = choices.get(0);
                                JsonNode delta = choice.has("delta") ? choice.path("delta") : choice.path("message");
                                String fr = textOrNull(choice.path("finish_reason"));
                                if (fr != null) {
                                    finishReason[0] = fr;
                                }
                                String rc = textOrNull(delta.path("reasoning_content"));
                                if (rc == null) {
                                    rc = textOrNull(delta.path("reasoning"));
                                }
                                if (rc != null) {
                                    gotAnything[0] = true;
                                    reasoning.append(rc);
                                    onDelta.accept("reasoning", rc);
                                }
                                String c = textOrNull(delta.path("content"));
                                if (c != null) {
                                    gotAnything[0] = true;
                                    content.append(c);
                                    onDelta.accept("content", c);
                                }
                                JsonNode tcs = delta.path("tool_calls");
                                if (tcs.isArray()) {
                                    for (JsonNode tc : tcs) {
                                        gotAnything[0] = true;
                                        int idx = tc.path("index").asInt(0);
                                        ToolCallAcc acc = toolAcc.computeIfAbsent(idx, k -> new ToolCallAcc());
                                        String id = textOrNull(tc.path("id"));
                                        if (id != null) {
                                            acc.id = id;
                                        }
                                        JsonNode fn = tc.path("function");
                                        String name = textOrNull(fn.path("name"));
                                        if (name != null) {
                                            acc.name.append(name);
                                        }
                                        String args = textOrNull(fn.path("arguments"));
                                        if (args != null) {
                                            acc.arguments.append(args);
                                        }
                                    }
                                }
                            }
                        }
                        return null;
                    });
        } catch (ResourceAccessException e) {
            throw new BadGatewayException("连接失败或超时");
        } catch (UpstreamHttpException | BadGatewayException e) {
            throw e;
        } catch (Exception e) {
            log.warn("教师助手上游调用异常: {}", e.getClass().getSimpleName());
            throw new BadGatewayException("调用失败: " + e.getClass().getSimpleName());
        }

        if (httpStatus[0] != 0 && (httpStatus[0] < 200 || httpStatus[0] >= 300)) {
            throw new UpstreamHttpException(httpStatus[0], errBody[0]);
        }
        if (streamError[0] != null) {
            throw new BadGatewayException("上游返回错误：" + streamError[0]);
        }
        if (!gotAnything[0]) {
            throw new BadGatewayException("上游未返回任何内容");
        }

        List<ToolCallRequest> toolCalls = new ArrayList<>();
        for (Map.Entry<Integer, ToolCallAcc> e : toolAcc.entrySet()) {
            ToolCallAcc acc = e.getValue();
            String name = acc.name.toString().trim();
            if (name.isEmpty()) {
                continue;
            }
            String id = acc.id == null || acc.id.isBlank() ? "call_" + e.getKey() : acc.id;
            String args = acc.arguments.toString().trim();
            toolCalls.add(new ToolCallRequest(id, name, args.isEmpty() ? "{}" : args));
        }

        return new RoundResult(
                content.length() == 0 ? "" : content.toString(),
                reasoning.length() == 0 ? null : reasoning.toString(),
                toolCalls,
                finishReason[0]);
    }

    private static final class ToolCallAcc {
        String id;
        final StringBuilder name = new StringBuilder();
        final StringBuilder arguments = new StringBuilder();
    }

    private static String readBounded(java.io.InputStream in) {
        if (in == null) {
            return "";
        }
        try {
            byte[] bytes = in.readNBytes(1024);
            return new String(bytes, StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "";
        }
    }

    private static String errorText(JsonNode error) {
        if (error.isTextual()) {
            return error.asText();
        }
        String msg = textOrNull(error.path("message"));
        return msg != null ? msg : error.toString();
    }

    private static String textOrNull(JsonNode node) {
        if (node == null || node.isMissingNode() || node.isNull()) {
            return null;
        }
        if (node.isTextual()) {
            String s = node.asText();
            return s.isEmpty() ? null : s;
        }
        return null;
    }

    /** base 规范化：去掉末尾 /，必要时补 /chat/completions。 */
    static String chatCompletionsUrl(String baseUrl) {
        String b = baseUrl == null ? "" : baseUrl.trim();
        while (b.endsWith("/")) {
            b = b.substring(0, b.length() - 1);
        }
        if (b.endsWith("/chat/completions")) {
            return b;
        }
        return b + "/chat/completions";
    }
}
