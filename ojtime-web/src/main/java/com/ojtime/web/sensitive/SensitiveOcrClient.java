package com.ojtime.web.sensitive;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 图片 OCR / 多模态客户端（阶段「敏感词 · 图片审核」）。
 *
 * <p>调用火山方舟 <b>OpenAI 兼容</b> 接口 {@code POST {baseUrl}/chat/completions}，把图片
 * 转成 {@code data:image/...;base64,<b64>} 后作为 {@code image_url} 消息发送，取回识别文本。</p>
 *
 * <p><b>失败模式：fail-open。超时 / 网络错误 / 非 2xx / ModelNotOpen / 鉴权失败 / 解析失败
 * 一律返回 {@link Result#ok()} = false（视为「未命中」）并记 WARN 日志，绝不抛到调用方</b>——
 * 宁可漏判不可阻塞用户上传（站长明确要求）。</p>
 *
 * <p>安全：apiKey 仅用于请求头，绝不写日志 / 响应；错误码只取上游 {@code error.code}。</p>
 */
@Component
public class SensitiveOcrClient {

    private static final Logger log = LoggerFactory.getLogger(SensitiveOcrClient.class);

    /** 上游单张图片建议上限（base64 前）。超过则由调用方跳过。 */
    public static final int MAX_IMAGE_BYTES = 4 * 1024 * 1024;

    private final ObjectMapper objectMapper;

    public SensitiveOcrClient(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    /** OCR 结果。ok=false 表示本次「未取得识别文本」（含一切失败），调用方按未命中处理。 */
    public record Result(boolean ok, String text, String errorCode) {

        public static Result hit(String text) {
            return new Result(true, text == null ? "" : text, null);
        }

        public static Result fail(String code) {
            return new Result(false, "", code == null ? "ERROR" : code);
        }
    }

    /**
     * 识别图片中的文字。任何异常都转为 {@code ok=false}。
     *
     * @param cfg   运行期 OCR 配置（含 model / baseUrl / apiKey / timeout / prompt）
     * @param image 图片字节（原始上传/重编码后字节均可）
     * @param mime  图片 MIME（缺省 image/png）
     */
    public Result recognize(SensitiveSettings.OcrCfg cfg, byte[] image, String mime) {
        if (cfg == null || !cfg.usable()) {
            return Result.fail("NOT_CONFIGURED");
        }
        if (image == null || image.length == 0) {
            return Result.fail("EMPTY_IMAGE");
        }
        if (image.length > MAX_IMAGE_BYTES) {
            log.warn("OCR 跳过：图片过大 size={}B", image.length);
            return Result.fail("IMAGE_TOO_LARGE");
        }
        try {
            String dataUrl = "data:" + normalizeMime(mime) + ";base64,"
                    + Base64.getEncoder().encodeToString(image);
            Map<String, Object> body = buildBody(cfg, dataUrl);
            return call(cfg, body);
        } catch (Exception e) {
            log.warn("OCR 调用异常（视为未命中）: {}", e.toString());
            return Result.fail("EXCEPTION");
        }
    }

    // ------------------------------------------------------------------

    private Map<String, Object> buildBody(SensitiveSettings.OcrCfg cfg, String dataUrl) {
        List<Map<String, Object>> content = new ArrayList<>();
        Map<String, Object> img = new LinkedHashMap<>();
        img.put("type", "image_url");
        Map<String, Object> imgUrl = new LinkedHashMap<>();
        imgUrl.put("url", dataUrl);
        img.put("image_url", imgUrl);
        content.add(img);

        Map<String, Object> text = new LinkedHashMap<>();
        text.put("type", "text");
        text.put("text", cfg.prompt() == null || cfg.prompt().isBlank()
                ? "识别图中所有文字，原样输出" : cfg.prompt());
        content.add(text);

        Map<String, Object> userMsg = new LinkedHashMap<>();
        userMsg.put("role", "user");
        userMsg.put("content", content);

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", cfg.model());
        body.put("messages", List.of(userMsg));
        body.put("stream", false);
        return body;
    }

    private Result call(SensitiveSettings.OcrCfg cfg, Map<String, Object> body) {
        String url = chatCompletionsUrl(cfg.baseUrl());
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofMillis(cfg.timeoutMs()));
        factory.setReadTimeout(Duration.ofMillis(cfg.timeoutMs()));
        RestClient client = RestClient.builder().requestFactory(factory).build();

        String resp;
        try {
            // 读 byte[] 再手动 UTF-8 解码：不依赖上游 Content-Type
            // （火山方舟有时返回 application/octet-stream，会让 String 转换器拒绝）
            byte[] bytes = client.post()
                    .uri(url)
                    .contentType(MediaType.APPLICATION_JSON)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + cfg.apiKey())
                    .body(body)
                    .retrieve()
                    .body(byte[].class);
            resp = (bytes == null || bytes.length == 0) ? null : new String(bytes, StandardCharsets.UTF_8);
        } catch (RestClientResponseException e) {
            String code = extractErrorCode(e.getResponseBodyAsString());
            log.warn("OCR 上游非 2xx（视为未命中）: status={} code={}",
                    e.getStatusCode().value(), code);
            return Result.fail(code != null ? code : ("HTTP_" + e.getStatusCode().value()));
        } catch (ResourceAccessException e) {
            log.warn("OCR 连接超时/失败（视为未命中）: {}", e.getMessage());
            return Result.fail("TIMEOUT");
        } catch (Exception e) {
            log.warn("OCR 请求失败（视为未命中）: {}", e.toString());
            return Result.fail("REQUEST_ERROR");
        }

        if (resp == null || resp.isBlank()) {
            log.warn("OCR 返回空响应（视为未命中）");
            return Result.fail("EMPTY_RESPONSE");
        }
        try {
            JsonNode root = objectMapper.readTree(resp);
            JsonNode err = root.path("error");
            if (!err.isMissingNode() && !err.isNull()) {
                String code = err.path("code").asText(null);
                log.warn("OCR 上游 error（视为未命中）: code={}", code);
                return Result.fail(code != null ? code : "UPSTREAM_ERROR");
            }
            JsonNode content = root.path("choices").path(0).path("message").path("content");
            return Result.hit(contentText(content));
        } catch (Exception e) {
            log.warn("OCR 响应解析失败（视为未命中）: {}", e.toString());
            return Result.fail("PARSE_ERROR");
        }
    }

    /** 兼容纯文本 content 与内容数组（取 text 片段拼接）。 */
    private static String contentText(JsonNode content) {
        if (content == null || content.isMissingNode() || content.isNull()) {
            return "";
        }
        if (content.isTextual()) {
            return content.asText();
        }
        if (content.isArray()) {
            StringBuilder sb = new StringBuilder();
            for (JsonNode p : content) {
                if (p.isTextual()) {
                    sb.append(p.asText());
                } else if (p.has("text")) {
                    sb.append(p.path("text").asText(""));
                }
            }
            return sb.toString();
        }
        return content.asText("");
    }

    private String extractErrorCode(String body) {
        if (body == null || body.isBlank()) {
            return null;
        }
        try {
            JsonNode root = objectMapper.readTree(body);
            String code = root.path("error").path("code").asText(null);
            if (code != null) {
                return code;
            }
            return root.path("code").asText(null);
        } catch (Exception e) {
            return null;
        }
    }

    /** base 规范化：去末尾 /，必要时补 /chat/completions。 */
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

    static String normalizeMime(String mime) {
        if (mime == null || mime.isBlank()) {
            return "image/png";
        }
        String m = mime.trim().toLowerCase(java.util.Locale.ROOT);
        if (m.startsWith("image/")) {
            return m;
        }
        return "image/png";
    }
}
