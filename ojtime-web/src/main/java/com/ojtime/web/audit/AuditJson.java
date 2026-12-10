package com.ojtime.web.audit;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.NullNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.node.TextNode;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.springframework.web.multipart.MultipartFile;

import java.util.Iterator;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 审计 JSON 工具（阶段57）：把任意对象转成「脱敏 + 截断」的 Jackson 树。
 *
 * <p><b>设计原则（站长口径）：「敏感信息不入日志」≠「敏感操作不记日志」。</b>
 * 敏感操作照常留痕（谁 / 何时 / 对谁 / 做了什么 / 成功与否），只是<b>具体值</b>不落库。</p>
 *
 * <p>脱敏规则：</p>
 * <ol>
 *   <li><b>键名黑名单</b>：键名（任意层级）命中敏感词（password / passwd / pwd / secret /
 *       token / apiKey / authorization / credential / salt / private key 等，大小写不敏感）
 *       → 值替换为 {@code ***}，<b>但保留键名</b>（即「该字段已变更」这一事实入日志）。</li>
 *   <li><b>内嵌 JSON 再扫描</b>：字符串值若本身是 JSON（如系统设置 {@code ai.providers} 的
 *       JSON 文本），先解析再按同一规则递归脱敏，防止 {@code apiKey} 藏在字符串里漏出去。</li>
 *   <li><b>文件 / 字节</b>：{@code MultipartFile} 只记文件名与大小；{@code byte[]} 只记长度。</li>
 *   <li><b>截断</b>：超长文本截断，防日志膨胀。</li>
 * </ol>
 */
final class AuditJson {

    private AuditJson() {
    }

    /** 审计专用 ObjectMapper（带 JavaTime，支持 OffsetDateTime）。 */
    static final ObjectMapper MAPPER = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.FAIL_ON_EMPTY_BEANS)
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

    /** 敏感键名（大小写不敏感，子串匹配）。 */
    private static final Pattern SENSITIVE = Pattern.compile(
            "(?i)(password|passwd|pwd|secret|token|api[_-]?key|apikey|authorization|credential|salt|private[_-]?key)");

    /**
     * 「大块正文」键名（大小写不敏感，精确匹配）：这些字段値很大且对审计无意义，
     * 只记「字段存在 + 长度」，不记具体内容（避免题面全文/代码/错误日志等把日志撑爆）。
     */
    private static final java.util.Set<String> BULK_KEYS = java.util.Set.of(
            "content", "description", "code", "codepath", "compilermsg", "compiler_msg",
            "text", "template", "systemprompt", "system_prompt", "prompt", "answer",
            "explanation", "statement", "rendererdata");

    /** 单个字符串最大留存长度（超出截断）。 */
    private static final int MAX_STRING = 2000;

    /** 递归最大深度（防御超深对象）。 */
    private static final int MAX_DEPTH = 8;

    /** 内嵌 JSON 解析上限（超过则按普通文本截断，不解析）。 */
    private static final int MAX_EMBEDDED_JSON = 20000;

    /** 脱敏占位。 */
    static final String MASK = "***";

    static ObjectNode newObjectNode() {
        return MAPPER.createObjectNode();
    }

    static String toJson(JsonNode node) {
        try {
            return MAPPER.writeValueAsString(node);
        } catch (Exception e) {
            return null;
        }
    }

    /** 把任意值转成脱敏后的 JSON 树。 */
    static JsonNode sanitize(Object value) {
        return sanitize(value, 0);
    }

    private static JsonNode sanitize(Object value, int depth) {
        if (value == null) {
            return NullNode.getInstance();
        }
        if (value instanceof MultipartFile mf) {
            ObjectNode o = MAPPER.createObjectNode();
            o.put("file", mf.getOriginalFilename());
            o.put("size", mf.getSize());
            return o;
        }
        if (value instanceof byte[] bytes) {
            ObjectNode o = MAPPER.createObjectNode();
            o.put("bytes", bytes.length);
            return o;
        }
        if (value instanceof CharSequence || value instanceof Number || value instanceof Boolean) {
            return textOrEmbeddedJson(MAPPER.valueToTree(value), depth);
        }
        if (depth >= MAX_DEPTH) {
            return TextNode.valueOf(String.valueOf(value));
        }
        JsonNode node;
        try {
            node = MAPPER.valueToTree(value);
        } catch (Exception e) {
            return TextNode.valueOf(String.valueOf(value));
        }
        return redact(node, depth);
    }

    /** 递归脱敏 / 截断。 */
    private static JsonNode redact(JsonNode node, int depth) {
        if (node == null || node.isNull()) {
            return NullNode.getInstance();
        }
        if (node.isObject()) {
            ObjectNode out = MAPPER.createObjectNode();
            Iterator<Map.Entry<String, JsonNode>> it = node.fields();
            while (it.hasNext()) {
                Map.Entry<String, JsonNode> e = it.next();
                if (isSensitiveKey(e.getKey())) {
                    // 保留键名，值占位：记录「该字段已变更」，不记具体值
                    out.put(e.getKey(), MASK);
                } else if (isBulkKey(e.getKey())) {
                    // 大块正文（题面/代码/错误日志等）：只记长度，不记内容
                    out.put(e.getKey(), bulkPlaceholder(e.getValue()));
                } else {
                    out.set(e.getKey(), redact(e.getValue(), depth + 1));
                }
            }
            return out;
        }
        if (node.isArray()) {
            ArrayNode out = MAPPER.createArrayNode();
            for (JsonNode child : node) {
                out.add(redact(child, depth + 1));
            }
            return out;
        }
        return textOrEmbeddedJson(node, depth);
    }

    /**
     * 文本节点：若是「内嵌 JSON」则解析后递归脱敏（防 {@code ai.providers} 这类字符串
     * 里藏着 apiKey），否则按长度截断。
     */
    private static JsonNode textOrEmbeddedJson(JsonNode node, int depth) {
        if (node == null || !node.isTextual()) {
            return node;
        }
        String s = node.asText();
        String t = s.strip();
        if (depth < MAX_DEPTH
                && t.length() >= 2
                && t.length() <= MAX_EMBEDDED_JSON
                && (t.charAt(0) == '{' || t.charAt(0) == '[')) {
            try {
                JsonNode parsed = MAPPER.readTree(t);
                if (parsed != null && (parsed.isObject() || parsed.isArray())) {
                    return redact(parsed, depth + 1);
                }
            } catch (Exception ignored) {
                // 不是合法 JSON → 当普通文本处理
            }
        }
        return truncate(node);
    }

    /** 键名是否为敏感字段。 */
    static boolean isSensitiveKey(String key) {
        return key != null && SENSITIVE.matcher(key).find();
    }

    /** 键名是否为「大块正文」字段。 */
    static boolean isBulkKey(String key) {
        return key != null && BULK_KEYS.contains(key.toLowerCase(java.util.Locale.ROOT));
    }

    /** 大块正文占位：文本/数组/对象只记长度形态。 */
    private static String bulkPlaceholder(JsonNode v) {
        if (v == null || v.isNull()) {
            return null;
        }
        if (v.isTextual()) {
            return "[" + v.asText().length() + " chars]";
        }
        if (v.isArray()) {
            return "[" + v.size() + " items]";
        }
        if (v.isObject()) {
            return "[object]";
        }
        return "[…]";
    }

    /** 截断超长文本节点。 */
    private static JsonNode truncate(JsonNode node) {
        if (node != null && node.isTextual() && node.asText().length() > MAX_STRING) {
            return TextNode.valueOf(node.asText().substring(0, MAX_STRING) + "…(truncated)");
        }
        return node;
    }
}
