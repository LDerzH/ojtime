package com.ojtime.web.audit;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link AuditJson} 脱敏规则测试（阶段57）。
 *
 * <p>核心口径：敏感操作照常留痕，但敏感<b>值</b>不落库（键名保留、值占位 {@code ***}）。</p>
 */
class AuditJsonTest {

    @Test
    void 敏感字段值被脱敏但键名保留() {
        Map<String, Object> in = new LinkedHashMap<>();
        in.put("username", "stu01");
        in.put("password", "P@ssw0rd!");
        JsonNode n = AuditJson.sanitize(in);
        assertEquals("stu01", n.get("username").asText());
        assertEquals(AuditJson.MASK, n.get("password").asText());
    }

    @Test
    void 大块正文只记长度不记内容() {
        Map<String, Object> in = new LinkedHashMap<>();
        in.put("title", "A+B");
        in.put("content", "# 题目描述\n输入两个整数...（很长）");
        in.put("code", "a,b=map(int,input().split())\nprint(a+b)");
        JsonNode n = AuditJson.sanitize(in);
        assertEquals("A+B", n.get("title").asText());
        assertFalse(n.get("content").asText().contains("题目描述"), "content 正文不应入日志");
        assertTrue(n.get("content").asText().startsWith("["), "content 应只记长度形态");
        assertFalse(n.get("code").asText().contains("print"), "code 不应入日志");
    }

    @Test
    void 数组里对象的大块正文也被精简() {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("problemId", 1);
        item.put("content", "题面全文很长很长……");
        Map<String, Object> in = new LinkedHashMap<>();
        in.put("problems", List.of(item));
        JsonNode n = AuditJson.sanitize(in);
        JsonNode p0 = n.get("problems").get(0);
        assertEquals(1, p0.get("problemId").asInt());
        assertFalse(p0.get("content").asText().contains("题面"), "数组内 content 也应被精简");
    }

    @Test
    void 多种敏感键名_大小写不敏感() {
        Map<String, Object> in = new LinkedHashMap<>();
        in.put("newPassword", "abc");
        in.put("apiKey", "sk-123456");
        in.put("API_KEY", "x");
        in.put("token", "t");
        in.put("mail.password", "p");
        in.put("salt", "s");
        in.put("credential", "c");
        JsonNode n = AuditJson.sanitize(in);
        assertEquals(AuditJson.MASK, n.get("newPassword").asText());
        assertEquals(AuditJson.MASK, n.get("apiKey").asText());
        assertEquals(AuditJson.MASK, n.get("API_KEY").asText());
        assertEquals(AuditJson.MASK, n.get("token").asText());
        assertEquals(AuditJson.MASK, n.get("mail.password").asText());
        assertEquals(AuditJson.MASK, n.get("salt").asText());
        assertEquals(AuditJson.MASK, n.get("credential").asText());
    }

    @Test
    void 非敏感字段原样保留() {
        Map<String, Object> in = new LinkedHashMap<>();
        in.put("amount", 100);
        in.put("reason", "管理员调整");
        in.put("enabled", true);
        JsonNode n = AuditJson.sanitize(in);
        assertEquals(100, n.get("amount").asInt());
        assertEquals("管理员调整", n.get("reason").asText());
        assertTrue(n.get("enabled").asBoolean());
    }

    @Test
    void 内嵌JSON字符串里的apiKey也会被脱敏() {
        String providers = "[{\"name\":\"deepseek\",\"baseUrl\":\"https://api.deepseek.com/v1\","
                + "\"apiKey\":\"sk-hidden\",\"model\":\"deepseek-chat\",\"enabled\":true}]";
        Map<String, Object> in = new LinkedHashMap<>();
        in.put("ai.providers", providers);
        JsonNode n = AuditJson.sanitize(in);
        JsonNode arr = n.get("ai.providers");
        assertTrue(arr.isArray(), "内嵌 JSON 应被解析为数组");
        assertEquals("deepseek", arr.get(0).get("name").asText());
        assertEquals("deepseek-chat", arr.get(0).get("model").asText());
        assertEquals(AuditJson.MASK, arr.get(0).get("apiKey").asText());
    }

    @Test
    void 嵌套对象数组里的敏感字段也脱敏() {
        Map<String, Object> provider = new LinkedHashMap<>();
        provider.put("name", "p1");
        provider.put("secretKey", "s");
        JsonNode n = AuditJson.sanitize(Map.of("providers", List.of(provider)));
        JsonNode first = n.get("providers").get(0);
        assertEquals("p1", first.get("name").asText());
        assertEquals(AuditJson.MASK, first.get("secretKey").asText());
    }

    @Test
    void 超长文本被截断() {
        String longText = "a".repeat(5000);
        // 用非 bulk 键（note）：普通长文本走「截断」而非「只记长度」
        JsonNode n = AuditJson.sanitize(Map.of("note", longText));
        String out = n.get("note").asText();
        assertTrue(out.length() < longText.length());
        assertTrue(out.endsWith("…(truncated)"));
    }

    @Test
    void 非法内嵌JSON按普通文本处理() {
        JsonNode n = AuditJson.sanitize(Map.of("note", "[not json"));
        assertEquals("[not json", n.get("note").asText());
    }

    @Test
    void 敏感键名识别() {
        assertTrue(AuditJson.isSensitiveKey("password"));
        assertTrue(AuditJson.isSensitiveKey("PassWord"));
        assertTrue(AuditJson.isSensitiveKey("api_key"));
        assertTrue(AuditJson.isSensitiveKey("apiKey"));
        assertFalse(AuditJson.isSensitiveKey("username"));
        assertFalse(AuditJson.isSensitiveKey("title"));
        assertFalse(AuditJson.isSensitiveKey(null));
    }
}
