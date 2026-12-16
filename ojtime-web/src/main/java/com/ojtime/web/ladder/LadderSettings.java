package com.ojtime.web.ladder;

import com.ojtime.web.duel.DuelRules;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ojtime.web.ladder.dto.LadderTierVO;
import com.ojtime.web.setting.SystemSettingService;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 天梯参数读取（全部来自 {@code system_setting}，后台可调）。
 *
 * <p>键位：{@code ladder.enabled} / {@code ladder.initialRating} / {@code ladder.k} /
 * {@code ladder.minRating} / {@code ladder.maxRating} / {@code ladder.minParticipants} /
 * {@code ladder.includeKinds} / {@code ladder.rules} / {@code ladder.tiers} / {@code ladder.note}。</p>
 *
 * <p>一次 {@link #load()} 读一份不可变 {@link Config}，供整轮结算复用，避免逐场重复查库。</p>
 */
@Component
public class LadderSettings {

    private final SystemSettingService settings;
    private final ObjectMapper objectMapper;

    public LadderSettings(SystemSettingService settings, ObjectMapper objectMapper) {
        this.settings = settings;
        this.objectMapper = objectMapper;
    }

    public Config load() {
        Config c = new Config();
        c.enabled = bool("ladder.enabled", true);
        c.initialRating = intOf("ladder.initialRating", 1500);
        c.k = intOf("ladder.k", 100);
        c.minRating = intOf("ladder.minRating", 100);
        c.maxRating = intOf("ladder.maxRating", 4000);
        c.minParticipants = Math.max(1, intOf("ladder.minParticipants", 2));
        c.includeKinds = csv("ladder.includeKinds");
        c.rules = csv("ladder.rules");
        c.tiers = parseTiers(settings.getRaw("ladder.tiers"));
        c.note = settings.getRaw("ladder.note");
        return c;
    }

    private boolean bool(String key, boolean def) {
        String v = settings.getRaw(key);
        if (v == null || v.isBlank()) {
            return def;
        }
        String t = v.trim();
        return "true".equalsIgnoreCase(t) || "1".equals(t) || "on".equalsIgnoreCase(t) || "yes".equalsIgnoreCase(t);
    }

    private int intOf(String key, int def) {
        String v = settings.getRaw(key);
        if (v == null || v.isBlank()) {
            return def;
        }
        try {
            return Integer.parseInt(v.trim());
        } catch (NumberFormatException e) {
            return def;
        }
    }

    /** 逗号分隔 → 小写去空集合；空串 → 空集（= 不限）。 */
    private Set<String> csv(String key) {
        Set<String> out = new LinkedHashSet<>();
        String v = settings.getRaw(key);
        if (v == null || v.isBlank()) {
            return out;
        }
        for (String part : v.split(",")) {
            String t = part.trim().toLowerCase(Locale.ROOT);
            if (!t.isEmpty()) {
                out.add(t);
            }
        }
        return out;
    }

    /** 段位 JSON → 列表（按 min 升序）；解析失败或为空则回退内置默认档。 */
    private List<LadderTierVO> parseTiers(String json) {
        if (json != null && !json.isBlank()) {
            try {
                List<LadderTierVO> list = objectMapper.readValue(json, new TypeReference<List<LadderTierVO>>() {
                });
                if (list != null && !list.isEmpty()) {
                    list.removeIf(t -> t == null || t.getName() == null);
                    list.sort((a, b) -> Integer.compare(
                            a.getMin() == null ? 0 : a.getMin(), b.getMin() == null ? 0 : b.getMin()));
                    if (!list.isEmpty()) {
                        return list;
                    }
                }
            } catch (Exception ignored) {
                // 配置损坏 → 回退默认
            }
        }
        return defaultTiers();
    }

    private static List<LadderTierVO> defaultTiers() {
        List<LadderTierVO> list = new ArrayList<>();
        list.add(makeTier("灰", 0, "#8a8a8a"));
        list.add(makeTier("绿", 950, "#4a9e4b"));
        list.add(makeTier("青", 1050, "#17b3a3"));
        list.add(makeTier("蓝", 1150, "#4a90d9"));
        list.add(makeTier("紫", 1250, "#8e5ad9"));
        list.add(makeTier("橙", 1400, "#e6a23c"));
        list.add(makeTier("红", 1600, "#e5484d"));
        return list;
    }

    private static LadderTierVO makeTier(String name, int min, String color) {
        LadderTierVO t = new LadderTierVO();
        t.setName(name);
        t.setMin(min);
        t.setColor(color);
        return t;
    }

    /**
     * 不可变参数快照。
     */
    public static class Config {

        public boolean enabled;
        public int initialRating;
        public int k;
        public int minRating;
        public int maxRating;
        public int minParticipants;
        /** 计入天梯的比赛类型（小写；空 = 不限，通常为 contest）。 */
        public Set<String> includeKinds;
        /** 计入天梯的赛制（小写；空 = 不限）。 */
        public Set<String> rules;
        public List<LadderTierVO> tiers;
        public String note;

        /** 按分取段位（取不超过分的最高一档）。 */
        public LadderTierVO tierOf(int rating, Integer matches) {
            if (matches == null || matches < DuelRules.PLACEMENT_MATCHES) {
                return makeTier("未定级", 0, "#8a8a8a");
            }
            LadderTierVO cur = tiers.isEmpty() ? null : tiers.get(0);
            for (LadderTierVO t : tiers) {
                int min = t.getMin() == null ? 0 : t.getMin();
                if (rating >= min) {
                    cur = t;
                } else {
                    break;
                }
            }
            return cur;
        }

        public int clamp(int rating) {
            return Math.max(minRating, Math.min(maxRating, rating));
        }
    }
}
