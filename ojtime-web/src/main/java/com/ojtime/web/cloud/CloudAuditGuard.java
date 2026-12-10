package com.ojtime.web.cloud;

import com.ojtime.web.sensitive.entity.SensitiveHitLog;
import com.ojtime.web.sensitive.mapper.SensitiveHitLogMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 云端文本审核闸门（阿里云内容安全，第二层）。
 *
 * <p>定位：本地敏感词/刷屏规则是第一层，本闸门只对<b>指定场景</b>（默认仅公开讨论）
 * 且额度未用完时调用云端，作为兜底。</p>
 *
 * <p><b>只标记不删除</b>：命中云端违规时<b>不直接拒绝</b>，而是记入审核日志
 * 供管理员复核，避免云端误判伤害正常用户。</p>
 *
 * <p><b>fail-open</b>：未配置 / 额度用尽 / 调用失败，一律放行。</p>
 */
@Component
public class CloudAuditGuard {

    private static final Logger log = LoggerFactory.getLogger(CloudAuditGuard.class);

    private static CloudAuditSettings settings;
    private static AliyunTextAuditClient client;
    private static SensitiveHitLogMapper hitMapper;

    public CloudAuditGuard(CloudAuditSettings settings, AliyunTextAuditClient client,
                           SensitiveHitLogMapper hitMapper) {
        CloudAuditGuard.settings = settings;
        CloudAuditGuard.client = client;
        CloudAuditGuard.hitMapper = hitMapper;
    }

    /**
     * 送审（异步语义由调用方决定，本方法同步但不抛异常）。
     *
     * @param scope 场景：discussion / solution / pm
     * @param uid   发送者
     * @param text  文本
     * @return 命中结果；未启用/未命中/失败均返回 null
     */
    public static AliyunTextAuditClient.Result audit(String scope, long uid, String text) {
        CloudAuditSettings s = settings;
        AliyunTextAuditClient c = client;
        if (s == null || c == null) {
            log.warn("云端审核未就绪: settings={} client={}", s == null ? "null" : "ok", c == null ? "null" : "ok");
            return null;
        }
        try {
            if (!s.enabled()) {
                log.info("云端审核未启用（enabled={} usable={}）",
                        s.rawPublic("cloud.audit.enabled"), s.aliyun().usable());
                return null;
            }
            if (!s.scopeEnabled(scope)) {
                log.info("云端审核场景未开启: {}", scope);
                return null;
            }
            if (text == null || text.isBlank()) {
                return null;
            }
            // 阿里云单次建议 ≤ 2000 字符，超长截断（只审开头部分，避免额外计费）
            String sample = text.length() > 2000 ? text.substring(0, 2000) : text;

            // 费用护栏：当日额度用尽直接放行
            if (!s.tryConsume()) {
                log.info("云端审核今日额度已用尽，跳过送审");
                return null;
            }
            AliyunTextAuditClient.Result r = c.audit(s.aliyun(), sample);
            log.info("云端审核结果: ok={} risky={} label={} conf={} err={}",
                    r.ok(), r.risky(), r.label(), r.confidence(), r.errorCode());
            if (r.ok() && r.risky()) {
                writeLog(uid, scope, sample, r);
                return r;
            }
            return null;
        } catch (Exception e) {
            log.warn("云端审核异常（fail-open）: {}", e.toString());
            return null;
        }
    }

    /** 写入命中日志（source=cloud），供管理员复核。只记摘要，不存全文。 */
    private static void writeLog(long uid, String scope, String text, AliyunTextAuditClient.Result r) {
        SensitiveHitLogMapper m = hitMapper;
        if (m == null) {
            return;
        }
        try {
            SensitiveHitLog e = new SensitiveHitLog();
            e.setUserId(uid);
            e.setWord("[cloud]" + r.label());
            // 云端命中按「提示」级记录（不自动处置，人工复核）
            e.setLevel(1);
            e.setScope(scope);
            e.setContentExcerpt(text.length() > 200 ? text.substring(0, 200) : text);
            e.setAction("hint");
            e.setSource("cloud");
            m.insert(e);
        } catch (Exception ex) {
            log.warn("云端审核日志写入失败: {}", ex.toString());
        }
    }
}
