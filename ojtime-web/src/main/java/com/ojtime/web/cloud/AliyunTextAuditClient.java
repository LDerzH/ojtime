package com.ojtime.web.cloud;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/**
 * 阿里云内容安全 · 文本审核客户端（预留接口，填入 AccessKey 即可启用）。
 *
 * <p>调用「内容安全 2.0」文本审核接口（Green 2022-03-02 TextModeration），
 * 使用 RPC 风格签名（HMAC-SHA1，签名方法 v1）。</p>
 *
 * <p><b>分层审核定位</b>：本客户端只作为<b>第二层</b>，仅对「公开讨论」等指定场景、
 * 且本地规则未命中的内容调用，避免全量调用产生费用。每日调用上限在配置中可调。</p>
 *
 * <p><b>失败模式：fail-open</b>。任何异常（未配置 / 超时 / 非 2xx / 签名错误 / 配额用尽）
 * 都返回 {@code ok=false}（视为未命中），并记 WARN，绝不阻断用户发布。</p>
 *
 * <p><b>安全</b>：AccessKeySecret 只参与本地签名计算，绝不写日志、绝不出现在响应中。</p>
 */
@Component
public class AliyunTextAuditClient {

    private static final Logger log = LoggerFactory.getLogger(AliyunTextAuditClient.class);

    /** 阿里云内容安全 2.0 文本审核端点 */
    private static final String ENDPOINT = "https://green-cip.cn-shanghai.aliyuncs.com/";
    private static final String API_VERSION = "2022-03-02";
    private static final String ACTION = "TextModeration";
    private static final String SERVICE = "green-cip";

    private final ObjectMapper objectMapper;

    public AliyunTextAuditClient(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    /**
     * 审核结果。
     *
     * @param ok          是否成功取得结果（false = 调用失败，调用方按未命中放行）
     * @param risky       ok=true 时有效：是否判定为违规
     * @param label       违规标签（如 porn / abuse / ad / political_content）
     * @param confidence  置信度 0~100
     * @param errorCode   失败原因
     */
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
     * 送审一段文本。
     *
     * @param cfg  运行期配置（AccessKeyId / Secret / 场景 service）
     * @param text 待审文本（建议 ≤ 2000 字符，超长由调用方截断）
     */
    public Result audit(CloudAuditSettings.AliyunCfg cfg, String text) {
        if (cfg == null || !cfg.usable()) {
            return Result.fail("NOT_CONFIGURED");
        }
        if (text == null || text.isBlank()) {
            return Result.pass();
        }
        try {
            SimpleClientHttpRequestFactory f = new SimpleClientHttpRequestFactory();
            f.setConnectTimeout(Duration.ofMillis(cfg.timeoutMs()));
            f.setReadTimeout(Duration.ofMillis(cfg.timeoutMs()));
            RestClient client = RestClient.builder().requestFactory(f).build();

            String serviceParams = "{\"content\":" + objectMapper.writeValueAsString(text) + "}";
            String resp = client.post()
                    .uri(URI.create(signedUrl(cfg, serviceParams)))
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .retrieve()
                    .body(String.class);

            return parse(resp);
        } catch (Exception e) {
            // fail-open：任何失败都不阻断用户发布
            log.warn("阿里云文本审核调用失败（fail-open）: {}", e.toString());
            return Result.fail(shortError(e));
        }
    }

    /** 解析响应。内容安全 2.0 返回 Data.labels（逗号分隔的违规标签）与 Data.reason。 */
    private Result parse(String resp) {
        try {
            JsonNode root = objectMapper.readTree(resp);
            JsonNode data = root.path("Data");
            if (data.isMissingNode() || data.isNull()) {
                return Result.fail("NO_DATA");
            }
            // Data 可能是 JSON 字符串，需二次解析
            JsonNode d = data.isTextual() ? objectMapper.readTree(data.asText()) : data;

            // 1) 新格式（内容安全 2.0）：labels 为逗号分隔标签串
            String labels = d.path("labels").asText("");
            if (!labels.isBlank()) {
                String first = labels.split(",")[0].trim();
                // riskLevel 为 high / medium 视为违规
                String reason = d.path("reason").asText("");
                int conf = reason.contains("\"riskLevel\":\"high\"") ? 90
                        : (reason.contains("\"riskLevel\":\"medium\"") ? 75 : 0);
                if (conf > 0) {
                    return Result.hit(first, conf);
                }
            }

            // 2) 兼容旧格式：Result 数组（Label / Confidence）
            JsonNode arr = d.path("Result");
            if (!arr.isArray() || arr.isEmpty()) {
                return Result.pass();
            }
            int maxConf = 0;
            String worst = null;
            for (JsonNode item : arr) {
                int conf = item.path("Confidence").asInt(0);
                if (conf > maxConf) {
                    maxConf = conf;
                    worst = item.path("Label").asText(null);
                }
            }
            if (worst != null && maxConf >= 70) {
                return Result.hit(worst, maxConf);
            }
            return Result.pass();
        } catch (Exception e) {
            log.warn("阿里云审核响应解析失败: {}", e.toString());
            return Result.fail("PARSE_ERROR");
        }
    }

    // ------------------------------------------------------------------
    // 阿里云 RPC 签名（v1）
    // ------------------------------------------------------------------

    private String signedUrl(CloudAuditSettings.AliyunCfg cfg, String serviceParams) throws Exception {
        // 阿里云 RPC 签名要求参数按 key 字典序排序
        Map<String, String> params = new TreeMap<>();
        params.put("Action", ACTION);
        params.put("Version", API_VERSION);
        params.put("Format", "JSON");
        params.put("AccessKeyId", cfg.accessKeyId());
        params.put("SignatureMethod", "HMAC-SHA1");
        params.put("SignatureVersion", "1.0");
        params.put("SignatureNonce", UUID.randomUUID().toString());
        params.put("Timestamp", ZonedDateTime.now(ZoneOffset.UTC)
                .format(DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss'Z'")));
        // 业务参数必须入签名（阿里云 RPC 风格：所有参数都在 query string）
        params.put("Service", cfg.service());
        params.put("ServiceParameters", serviceParams);

        StringBuilder canon = new StringBuilder();
        for (Map.Entry<String, String> e : params.entrySet()) {
            if (canon.length() > 0) {
                canon.append('&');
            }
            canon.append(percent(e.getKey())).append('=').append(percent(e.getValue()));
        }
        String stringToSign = "POST&" + percent("/") + "&" + percent(canon.toString());

        Mac mac = Mac.getInstance("HmacSHA1");
        mac.init(new SecretKeySpec((cfg.accessKeySecret() + "&").getBytes(StandardCharsets.UTF_8), "HmacSHA1"));
        String signature = Base64.getEncoder()
                .encodeToString(mac.doFinal(stringToSign.getBytes(StandardCharsets.UTF_8)));

        return ENDPOINT + "?" + canon + "&Signature=" + percent(signature);
    }

    /** 阿里云要求的 RFC3986 百分号编码。 */
    private static String percent(String s) throws Exception {
        return URLEncoder.encode(s, StandardCharsets.UTF_8)
                .replace("+", "%20")
                .replace("*", "%2A")
                .replace("%7E", "~");
    }

    private static String shortError(Exception e) {
        String m = e.getClass().getSimpleName();
        return m.length() > 40 ? m.substring(0, 40) : m;
    }
}
