package com.ojtime.web.sensitive;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.ojtime.web.audit.AuditService;
import com.ojtime.web.audit.entity.AuditLog;
import com.ojtime.web.message.mute.dto.MuteRowVO;
import com.ojtime.web.ratelimit.RateLimitGuard;
import com.ojtime.web.sensitive.entity.SensitiveHitLog;
import com.ojtime.web.sensitive.mapper.SensitiveHitLogMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 敏感词「命中落库 + 渐进处罚」执行器（阶段「敏感词过滤 + 自动禁言」）。
 *
 * <p><b>为什么单独一个 Bean</b>：命中日志与自动禁言必须在<b>独立事务</b>中提交——
 * 发布点本身在 {@code @Transactional} 内，随后因命中而抛 400 会回滚业务事务；
 * 若命中/禁言与其同事务会被一并回滚。故本类方法用 {@code REQUIRES_NEW}，
 * 且由 {@link SensitiveWordService} 通过 Spring 代理调用（非同对象自调用）。</p>
 *
 * <p>渐进处罚：<b>滑动窗口</b>统计 {@code sensitive.muteWindowMinutes} 内 level≥2 的命中数，
 * 达到 {@code sensitive.muteThreshold} 即禁言；level=3（硬拦）<b>首次即禁</b>，跳过阈值。
 * 窗口内已因敏感词被自动禁言过的用户不重复叠加（由 {@code applyBySystem} 内部判定）。</p>
 */
@Service
public class SensitiveEnforcer {

    private static final Logger log = LoggerFactory.getLogger(SensitiveEnforcer.class);

    private static final int EXCERPT_LEN = 200;

    /** 命中来源标签：正文 */
    public static final String SOURCE_TEXT = "text";
    /** 命中来源标签：图片 OCR */
    public static final String SOURCE_IMAGE = "image";

    /** 一次命中（词 + 级别）。 */
    public record Hit(String word, int level) {
    }

    private final SensitiveHitLogMapper hitMapper;
    private final com.ojtime.web.message.mute.MuteService muteService;
    private final AuditService auditService;

    public SensitiveEnforcer(SensitiveHitLogMapper hitMapper,
                             com.ojtime.web.message.mute.MuteService muteService,
                             AuditService auditService) {
        this.hitMapper = hitMapper;
        this.muteService = muteService;
        this.auditService = auditService;
    }

    /**
     * 落命中日志；命中被拦且满足条件时自动禁言。
     *
     * @param blocked 是否拦截（true=block 动作 / level3）
     * @param hard   是否硬拦（level3，首次即禁、跳过阈值）
     * @return 触发自动禁言时的 user_mute.id；否则 null
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Long recordAndEnforce(Long uid, String scope, String text,
                                 List<Hit> hits, SensitiveSettings.Cfg cfg,
                                 boolean blocked, boolean hard) {
        return recordAndEnforce(uid, scope, text, hits, cfg, blocked, hard, SOURCE_TEXT);
    }

    /**
     * 同上，额外标注来源（{@code text}=正文 / {@code image}=图片 OCR）。
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Long recordAndEnforce(Long uid, String scope, String text,
                                 List<Hit> hits, SensitiveSettings.Cfg cfg,
                                 boolean blocked, boolean hard, String source) {
        String excerpt = excerpt(text);
        String src = (source == null || source.isBlank()) ? SOURCE_TEXT : source;
        List<SensitiveHitLog> saved = new ArrayList<>();
        for (Hit h : hits) {
            SensitiveHitLog l = new SensitiveHitLog();
            l.setUserId(uid);
            l.setWord(h.word());
            l.setLevel(h.level());
            l.setScope(scope);
            l.setSource(src);
            l.setContentExcerpt(excerpt);
            l.setAction(actionOf(h.level(), blocked, cfg));
            l.setCreatedAt(OffsetDateTime.now());
            hitMapper.insert(l);
            saved.add(l);
        }

        // 限流联动：命中 level≥2（已达 / 未达禁言阈值均算）→ 施加冷却限流（best-effort）
        boolean anyLevel2 = false;
        for (Hit h : hits) {
            if (h.level() >= 2) {
                anyLevel2 = true;
                break;
            }
        }
        if (anyLevel2 && uid != null) {
            try {
                RateLimitGuard.onSensitiveHit(uid);
            } catch (Exception e) {
                log.warn("敏感词联动限流失败（不影响主流程）: uid={} err={}", uid, e.toString());
            }
        }

        Long muteId = null;
        if (blocked && uid != null) {
            long windowCount = countWindowHits(uid, cfg);
            boolean shouldMute = hard || windowCount >= cfg.muteThreshold();
            if (shouldMute) {
                try {
                    Duration d = cfg.muteDurationSeconds() <= 0
                            ? null : Duration.ofSeconds(cfg.muteDurationSeconds());
                    MuteRowVO row = muteService.applyBySystem(uid, cfg.muteScope(), d, "系统·敏感词触发");
                    if (row != null && row.getId() != null) {
                        muteId = row.getId();
                        for (SensitiveHitLog l : saved) {
                            if ("block".equals(l.getAction())) {
                                l.setMuteId(muteId);
                                hitMapper.updateById(l);
                            }
                        }
                        writeAudit(uid, hits, cfg, muteId, windowCount, hard);
                        log.info("敏感词自动禁言: userId={} muteId={} hard={} windowCount={}",
                                uid, muteId, hard, windowCount);
                    }
                } catch (Exception e) {
                    // 自动禁言失败不得影响「拦截」这一主结果
                    log.warn("敏感词自动禁言失败（不影响拦截）: userId={} err={}", uid, e.toString());
                }
            }
        }
        return muteId;
    }

    /** 窗口内 level≥2 的命中数（含本次已落库的记录）。 */
    private long countWindowHits(Long uid, SensitiveSettings.Cfg cfg) {
        OffsetDateTime since = OffsetDateTime.now().minusMinutes(cfg.muteWindowMinutes());
        Long n = hitMapper.selectCount(new LambdaQueryWrapper<SensitiveHitLog>()
                .eq(SensitiveHitLog::getUserId, uid)
                .ge(SensitiveHitLog::getLevel, 2)
                .ge(SensitiveHitLog::getCreatedAt, since));
        return n == null ? 0L : n;
    }

    private static String actionOf(int level, boolean blocked, SensitiveSettings.Cfg cfg) {
        if (level <= 1) {
            return "hint";
        }
        if (blocked) {
            return "block";
        }
        // 未拦截的 level2（replace 模式）→ 替换放行
        return SensitiveSettings.ACTION_REPLACE.equals(cfg.action()) ? "replace" : "hint";
    }

    private void writeAudit(Long uid, List<Hit> hits, SensitiveSettings.Cfg cfg,
                            Long muteId, long windowCount, boolean hard) {
        try {
            StringBuilder words = new StringBuilder();
            int maxLevel = 0;
            for (Hit h : hits) {
                if (words.length() > 0) {
                    words.append(',');
                }
                words.append(h.word());
                maxLevel = Math.max(maxLevel, h.level());
            }
            AuditLog a = new AuditLog();
            a.setActorId(null);
            a.setActorName("system");
            a.setAction("sensitive.auto.mute");
            a.setTargetType("user");
            a.setTargetId(String.valueOf(uid));
            a.setSuccess(true);
            a.setCreatedAt(OffsetDateTime.now());
            a.setDetail("{\"reason\":\"敏感词触发自动禁言\",\"words\":\"" + escape(words.toString())
                    + "\",\"maxLevel\":" + maxLevel + ",\"hard\":" + hard
                    + ",\"windowCount\":" + windowCount + ",\"threshold\":" + cfg.muteThreshold()
                    + ",\"windowMinutes\":" + cfg.muteWindowMinutes()
                    + ",\"scope\":\"" + escape(String.join(",", cfg.muteScope()))
                    + "\",\"muteId\":" + muteId + "}");
            auditService.record(a);
        } catch (Exception e) {
            log.warn("敏感词自动禁言审计写入失败: {}", e.toString());
        }
    }

    private static String excerpt(String text) {
        if (text == null) {
            return "";
        }
        String t = text.replaceAll("\\s+", " ").trim();
        return t.length() <= EXCERPT_LEN ? t : t.substring(0, EXCERPT_LEN) + "…";
    }

    private static String escape(String s) {
        return s == null ? "" : s.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}
