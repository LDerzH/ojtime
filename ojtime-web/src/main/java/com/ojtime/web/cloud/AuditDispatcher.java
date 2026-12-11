package com.ojtime.web.cloud;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 内容审核调度器（主备自动切换）。
 *
 * <p><b>主方案</b>：阿里云内容安全。
 * <b>备用方案</b>：站内 AI 助手接口（{@code ai.providers}，与 AI 答疑共用同一套大模型配置）。</p>
 *
 * <p>调用顺序：</p>
 * <ol>
 *   <li>先走主方案（阿里云）——未配置 / 超时 / 报错 视为失败</li>
 *   <li>主方案失败 → 自动切<b>备用方案</b>（AI 助手接口）</li>
 *   <li>两边都失败 → 放行（fail-open，绝不阻断用户发布）</li>
 * </ol>
 *
 * <p><b>只标记不删除</b>：命中违规只写日志，交给审核流程处理，本类不改业务数据。</p>
 */
@Component
public class AuditDispatcher {

    private static final Logger log = LoggerFactory.getLogger(AuditDispatcher.class);

    /** 审核用的系统提示词：要求模型只回 JSON。 */
    private static final String SYSTEM_PROMPT = """
            你是内容审核助手。判断用户发布的内容是否违反社区规范。
            违规类型：辱骂脏话、色情低俗、广告引流、政治敏感、人身攻击、恶意刷屏。
            注意：正常的学术讨论、题目讨论、代码讨论都不算违规，即使出现个别语气词。
            只输出 JSON，不要任何额外解释，格式：
            {"risky": true 或 false, "label": "违规类型或none", "reason": "一句话理由"}
            """;

    private static com.ojtime.web.ai.provider.AiProvider aiProvider;
    private static CloudAuditSettings settings;
    private static AliyunTextAuditClient aliyunClient;
    private static com.ojtime.web.sensitive.mapper.SensitiveHitLogMapper hitMapper;
    private static com.fasterxml.jackson.databind.ObjectMapper objectMapper;

    public AuditDispatcher(com.ojtime.web.ai.provider.AiProvider aiProvider,
                           CloudAuditSettings settings,
                           AliyunTextAuditClient aliyunClient,
                           com.ojtime.web.sensitive.mapper.SensitiveHitLogMapper hitMapper,
                           com.fasterxml.jackson.databind.ObjectMapper objectMapper) {
        AuditDispatcher.aiProvider = aiProvider;
        AuditDispatcher.settings = settings;
        AuditDispatcher.aliyunClient = aliyunClient;
        AuditDispatcher.hitMapper = hitMapper;
        AuditDispatcher.objectMapper = objectMapper;
    }

    /**
     * 审核一段文本（同步，不抛异常）。
     *
     * @param scope 场景：discussion / solution
     * @param uid   发送者
     * @param text  文本
     * @return 命中结果；未启用 / 未命中 / 全部失败均返回 null
     */
    public static Verdict audit(String scope, long uid, String text) {
        CloudAuditSettings s = settings;
        if (s == null || text == null || text.isBlank()) {
            return null;
        }
        try {
            if (!s.enabled()) {
                return null;
            }
            if (!s.scopeEnabled(scope)) {
                return null;
            }
            // 管理员 / 教师 / 站点所有者豁免审核（否则站长自己发帖也会被隐藏）
            if (isStaff()) {
                return null;
            }
            AuditLinkPolicy.Sample prepared = AuditLinkPolicy.prepare(text, s.siteBaseUrl());
            if (prepared.externalLink()) {
                return new Verdict(true, "站外链接待人工核对", "link", 0);
            }
            String auditText = prepared.text();
            if (auditText.isBlank()) {
                return null;
            }
            String sample = auditText.length() > 2000 ? auditText.substring(0, 2000) : auditText;

            if (!s.tryConsume()) {
                log.info("内容审核今日额度已用尽，放行");
                return null;
            }

            // ---- 1) 主方案：阿里云内容安全 ----
            CloudAuditSettings.AliyunCfg ac = s.backup();
            if (ac.enabled() && ac.usable()) {
                AliyunTextAuditClient.Result r = aliyunClient.audit(ac, sample);
                if (r.ok()) {
                    if (r.risky()) {
                        log.info("审核命中[阿里云]: scope={} uid={} label={}", scope, uid, r.label());
                        writeLog(uid, scope, sample, r.label(), "aliyun");
                        return new Verdict(true, r.label(), "aliyun", r.confidence());
                    }
                    return new Verdict(false, null, "aliyun", 0);
                }
                log.info("主方案(阿里云)失败({})，切换备用方案", r.errorCode());
            }

            // ---- 2) 备用方案：AI 助手接口 ----
            if (s.primary().enabled() && aiProvider != null && aiProvider.available()) {
                try {
                    var gen = aiProvider.generate("CONTENT_AUDIT", SYSTEM_PROMPT, sample);
                    Verdict v = parseAiOutput(gen == null ? null : gen.getText());
                    if (v != null) {
                        if (v.requiresReview()) {
                            log.info("审核命中[AI助手]: scope={} uid={} label={}", scope, uid, v.label());
                            writeLog(uid, scope, sample, v.label(), "ai");
                        }
                        return v;
                    }
                    log.warn("备用方案(AI助手)输出无法解析");
                } catch (Exception e) {
                    log.warn("备用方案(AI助手)也失败: {}", e.getClass().getSimpleName());
                }
            }
            return null;
        } catch (Exception e) {
            log.warn("审核调度异常（fail-open）: {}", e.toString());
            return null;
        }
    }

    /**
     * AI 语义复审（用于已命中违规的内容）。
     *
     * <p>拿到云审核的命中标签后，让 AI 助手结合上下文语义再判一次：
     * 是否真的该隐藏。返回 true = 认为可以放出。</p>
     *
     * <p>AI 不可用 / 输出无法解析 → 返回 false（保持隐藏，等人工）。</p>
     */
    public static AiOpinion aiSecondOpinion(String content, String hitLabel) {
        try {
            var p = aiProvider;
            if (p == null || !p.available()) {
                return AiOpinion.unknown("AI 助手未配置");
            }
            var s = settings;
            String auditText = AuditLinkPolicy.prepare(content, s == null ? null : s.siteBaseUrl()).text();
            String userPrompt = "待审内容：\n" + auditText
                    + "\n\n机器初判的违规标签：" + (hitLabel == null ? "未知" : hitLabel)
                    + "\n\n请结合语义判断：这段内容真的应该被隐藏吗？"
                    + "注意：正常的题目讨论、代码讨论、学术交流不应被隐藏，即使出现个别语气词；"
                    + "只有真正的人身攻击、色情、广告、政治敏感才应隐藏。"
                    + "只输出 JSON：{\"allow\": true 或 false, \"reason\": \"一句话理由\"}";

            var gen = p.generate("CONTENT_AUDIT", SYSTEM_PROMPT, userPrompt);
            String text = gen == null ? null : gen.getText();
            if (text == null || text.isBlank()) {
                return AiOpinion.unknown("AI 返回为空");
            }
            int a = text.indexOf('{');
            int b = text.lastIndexOf('}');
            if (a < 0 || b <= a) {
                return AiOpinion.unknown("AI 输出无法解析");
            }
            var j = objectMapper.readTree(text.substring(a, b + 1));
            boolean allow = j.path("allow").asBoolean(false);
            String reason = j.path("reason").asText("");
            log.info("AI 复审结果: allow={} reason={}", allow, reason);
            return new AiOpinion(true, allow, reason);
        } catch (Exception e) {
            log.warn("AI 复审失败: {}", e.toString());
            return AiOpinion.unknown("复审异常: " + e.getClass().getSimpleName());
        }
    }

    /**
     * AI 复审意见。
     *
     * @param done  是否成功得出结论
     * @param allow done=true 时有效：是否建议放出
     * @param reason 理由
     */
    public record AiOpinion(boolean done, boolean allow, String reason) {
        public static AiOpinion unknown(String why) {
            return new AiOpinion(false, false, why == null ? "未得出结论" : why);
        }
    }

    /** 解析 AI 助手返回的 JSON。解析不了返回 null（交给备用方案）。 */
    private static Verdict parseAiOutput(String content) {
        if (content == null || content.isBlank()) {
            return null;
        }
        try {
            int a = content.indexOf('{');
            int b = content.lastIndexOf('}');
            if (a < 0 || b <= a) {
                return null;
            }
            var j = objectMapper.readTree(content.substring(a, b + 1));
            boolean risky = j.path("risky").asBoolean(false);
            if (risky) {
                return new Verdict(true, j.path("label").asText("violation"), "ai", 85);
            }
            return new Verdict(false, null, "ai", 0);
        } catch (Exception e) {
            return null;
        }
    }

    /** 当前用户是否管理员/教师/站点所有者（豁免内容审核）。 */
    private static boolean isStaff() {
        try {
            var cu = com.ojtime.web.auth.AuthUtils.currentUser();
            if (cu == null) {
                return false;
            }
            return com.ojtime.web.auth.perm.PermissionService.has(
                            com.ojtime.web.auth.perm.PermKeys.IDENTITY_ADMIN)
                    || com.ojtime.web.auth.perm.PermissionService.has(
                            com.ojtime.web.auth.perm.PermKeys.IDENTITY_TEACHER)
                    || com.ojtime.web.auth.perm.PermissionService.has(
                            com.ojtime.web.auth.perm.PermKeys.DISCUSS_MODERATE);
        } catch (Exception e) {
            return false;
        }
    }

    /** 写命中日志（source=cloud），供审核流程与人工复核。 */
    private static void writeLog(long uid, String scope, String text, String label, String engine) {
        var m = hitMapper;
        if (m == null) {
            return;
        }
        try {
            var e = new com.ojtime.web.sensitive.entity.SensitiveHitLog();
            e.setUserId(uid);
            e.setWord("[cloud:" + engine + "]" + (label == null ? "violation" : label));
            e.setLevel(1);
            e.setScope(scope);
            e.setContentExcerpt(text.length() > 200 ? text.substring(0, 200) : text);
            e.setAction("hint");
            e.setSource("cloud");
            m.insert(e);
        } catch (Exception ex) {
            log.warn("审核日志写入失败: {}", ex.toString());
        }
    }

    /**
     * 审核结论。
     *
     * @param requiresReview 是否进入待审队列
     * @param label      违规标签
     * @param engine     来源：ai / aliyun / link
     * @param confidence 置信度
     */
    public record Verdict(boolean requiresReview, String label, String engine, int confidence) {
        public boolean manualOnly() {
            return "link".equals(engine);
        }
    }
}
