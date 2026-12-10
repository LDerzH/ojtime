package com.ojtime.web.aitask;

import com.ojtime.web.setting.SystemSettingService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

/**
 * AI 造题 → OpenClaw 造题 agent 的 hook 触发（172 / 173）。
 *
 * <p>与 {@code PmForwardService} 同源：复用系统设置里的网关 hook 端点与 token。</p>
 * <ul>
 *   <li>端点 / token：复用 {@code pmforward.url} / {@code pmforward.token}（同一 OpenClaw 网关 hook）；</li>
 *   <li>agent id：{@code aitask.agentId}（默认 {@code maker}）；</li>
 *   <li>sessionKey：172 为 {@code hook:aitask:&lt;taskId&gt;}；173 对话式为
 *       {@code hook:aimaker:&lt;sessionId&gt;}（均命中网关 allowedSessionKeyPrefixes 的 {@code hook:} 前缀）。</li>
 * </ul>
 *
 * <p>严格 <b>fail-open</b>：任何异常/超时都只记日志，绝不抛出——业务记录已建库，
 * agent 若没收到消息由老师重试；不得因 hook 失败而让调用方请求报错。</p>
 */
@Service
public class AiMakerHookService {

    private static final Logger log = LoggerFactory.getLogger(AiMakerHookService.class);

    /** 造题 agent 的默认 id（可用系统设置 aitask.agentId 覆盖）。 */
    private static final String DEFAULT_AGENT_ID = "maker";

    private final SystemSettingService settingService;

    private final HttpClient http = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .followRedirects(HttpClient.Redirect.NEVER)
            .connectTimeout(Duration.ofSeconds(3))
            .build();

    public AiMakerHookService(SystemSettingService settingService) {
        this.settingService = settingService;
    }

    private String cfg(String key) {
        try {
            String v = settingService.getRaw(key);
            return v == null ? "" : v.trim();
        } catch (Exception e) {
            return "";
        }
    }

    /**
     * 172：异步触发造题 agent（一次性任务）。
     *
     * @param taskId    任务 id
     * @param username  提出人用户名
     * @param userId    提出人 userId
     * @param userToken 为提出人签发的短期 JWT（agent 用它建题/上传 → owner=提出人）；只进 hook message，不落库/不写日志
     * @param prompt    老师的原始需求
     */
    public void trigger(Long taskId, String username, Long userId, String userToken, String prompt) {
        dispatch("hook:aitask:" + taskId, buildMessage(taskId, username, userId, userToken, prompt));
    }

    /**
     * 173：异步派发一条消息给造题 agent（对话式）。
     *
     * @param sessionKey 网关会话键（如 {@code hook:aimaker:<sessionId>}），同一会话复用以保持 agent 侧上下文连续
     * @param message    已组装好的消息文本（可能含提出人短期令牌，故 <b>不写日志</b>）
     */
    public void dispatch(String sessionKey, String message) {
        try {
            if (!"true".equalsIgnoreCase(cfg("aitask.enabled"))) {
                log.info("AI 造题 hook 未启用（aitask.enabled=false），消息仅入库 sessionKey={}", sessionKey);
                return;
            }
            String hookUrl = cfg("pmforward.url");
            String hookToken = cfg("pmforward.token");
            if (hookUrl.isBlank()) {
                log.warn("AI 造题 hook 未配置（pmforward.url 为空），消息仅入库 sessionKey={}", sessionKey);
                return;
            }
            String agentId = cfg("aitask.agentId");
            if (agentId.isBlank()) {
                agentId = DEFAULT_AGENT_ID;
            }
            String body = "{\"message\":" + jsonStr(message)
                    + ",\"agentId\":" + jsonStr(agentId)
                    + ",\"sessionKey\":" + jsonStr(sessionKey)
                    + ",\"deliver\":false}";
            HttpRequest req = HttpRequest.newBuilder(URI.create(hookUrl))
                    .timeout(Duration.ofSeconds(5))
                    .header("Content-Type", "application/json")
                    .header("Authorization", "Bearer " + hookToken)
                    .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                    .build();
            http.sendAsync(req, HttpResponse.BodyHandlers.discarding())
                    .thenAccept(r -> log.info("AI 造题 hook 已触发 sessionKey={} status={}", sessionKey, r.statusCode()))
                    .exceptionally(e -> {
                        log.warn("AI 造题 hook 失败(忽略) sessionKey={}: {}", sessionKey, e.getMessage());
                        return null;
                    });
        } catch (Exception e) {
            log.warn("AI 造题 hook 异常(忽略) sessionKey={}: {}", sessionKey, e.getMessage());
        }
    }

    /**
     * 172：组装一次性造题任务消息。
     *
     * <p>⚠️ 令牌只出现在这里（hook message 内），不入库、不写日志。</p>
     */
    private String buildMessage(Long taskId, String username, Long userId, String userToken, String prompt) {
        return "【AI 造题任务 #" + taskId + "】\n"
                + "提出人：" + username + "（userId=" + userId + "）\n\n"
                + "你（造题 agent）调用 OJTime 建题/上传接口时，请使用如下 Authorization 头\n"
                + "（这是该提出人的短期令牌，约 30 分钟内有效，仅限本次任务）：\n"
                + "Authorization: Bearer " + userToken + "\n\n"
                + "回填进度/结果请调用 POST /api/internal/ai-task-update\n"
                + "（body.secret 用 .qq-reply-secret 的值，taskId=" + taskId + "）。\n\n"
                + "需求：\n" + prompt + "\n\n"
                + "请按造题标准流程完成：写题面 → 写 std → 生成数据（含边界+多档规模）→ 与暴力对拍≥300组零差异 → "
                + "通过 OJTime API 建题并上传数据（用上面的 Bearer 令牌，题目 owner 即为提出人）。\n"
                + "状态取值：running（进行中）/ done（完成）/ failed（失败，填 error）。";
    }

    /** 极简 JSON 字符串转义（同 PmForwardService 口径）。 */
    private static String jsonStr(String s) {
        StringBuilder sb = new StringBuilder();
        sb.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '\\' -> sb.append("\\\\");
                case '"' -> sb.append("\\\"");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> {
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
                }
            }
        }
        sb.append('"');
        return sb.toString();
    }
}
