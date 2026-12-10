package com.ojtime.web.setting;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ojtime.web.ai.dto.AiProvider;
import com.ojtime.web.setting.mapper.SystemSettingMapper;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * AI 大模型配置（自 {@link SystemSettingService} 抽出）：{@code ai.*} 读取 +
 * {@code ai.providers} 的解析 / 掩码 / 保存规范化。
 *
 * <p><b>敏感项</b>：{@code ai.providers} 属私有配置，不出现在公开 GET；
 * 管理接口回显时每项 {@code apiKey} 只给<b>掩码</b>（如 {@code sk-****abcd}）；
 * 保存时某 provider 的 apiKey 若为掩码或空，则按 {@code name} 对回原值保留。
 * 真实值只经 {@link #providers()} 供内部（AI 服务）使用，绝不落日志/报告。</p>
 *
 * <p>本服务只读写 {@code ai.*} 相关键；通用键值读写仍由门面 {@link SystemSettingService}
 * 负责。对外方法签名与抽出前 {@code SystemSettingService} 内的同名逻辑保持一致。</p>
 */
@Service
public class AiProviderSettings {

    /** ai.providers 配置键。 */
    public static final String PROVIDERS_KEY = "ai.providers";

    /** ai.providers 单值最大长度（含多个 key，放宽）。 */
    public static final int MAX_PROVIDERS_LENGTH = 12000;

    private final SystemSettingMapper settingMapper;
    private final ObjectMapper objectMapper;

    public AiProviderSettings(SystemSettingMapper settingMapper, ObjectMapper objectMapper) {
        this.settingMapper = settingMapper;
        this.objectMapper = objectMapper;
    }

    /** AI 答疑是否开启（默认关闭）。 */
    public boolean isEnabled() {
        return SettingDefaults.parseBool(SettingDefaults.resolve(settingMapper, "ai.enabled"), false);
    }

    /** 比赛榜单 AI 分析是否开启（默认开启）。 */
    public boolean isContestAnalysisEnabled() {
        return SettingDefaults.parseBool(SettingDefaults.resolve(settingMapper, "ai.contestAnalysisEnabled"), true);
    }

    /** AI 系统提示（可能为空）。 */
    public String systemPrompt() {
        return SettingDefaults.trimToEmpty(SettingDefaults.resolve(settingMapper, "ai.systemPrompt"));
    }

    /** 每用户每日提问上限（默认 20；非法值回退 20）。 */
    public int dailyLimit() {
        String v = SettingDefaults.resolve(settingMapper, "ai.dailyLimit");
        if (v == null || v.isBlank()) {
            return 20;
        }
        try {
            return Integer.parseInt(v.trim());
        } catch (NumberFormatException e) {
            return 20;
        }
    }

    /** 大模型列表（<b>含真实 key</b>，仅供内部 AI 服务使用；顺序即优先级）。 */
    public List<AiProvider> providers() {
        return parseProviders(SettingDefaults.resolve(settingMapper, PROVIDERS_KEY));
    }

    /** 管理端回显：解析原始 JSON，掩码每项 apiKey 后再序列化。 */
    public String maskedProvidersJson(String raw) {
        return serializeProviders(maskProviders(parseProviders(raw)));
    }

    /** 保存 ai.providers：解析入参，掩码/空 key 按 name 对回原值，规范化后返回 JSON。 */
    public String normalizeForSave(String incoming) {
        List<AiProvider> in;
        try {
            in = objectMapper.readValue(incoming == null || incoming.isBlank() ? "[]" : incoming,
                    new TypeReference<List<AiProvider>>() {
                    });
        } catch (Exception e) {
            throw new IllegalArgumentException("ai.providers 必须是合法的 JSON 数组");
        }
        Map<String, String> existing = new HashMap<>();
        for (AiProvider p : parseProviders(SettingDefaults.resolve(settingMapper, PROVIDERS_KEY))) {
            if (p != null && p.getName() != null) {
                existing.put(p.getName().trim(), SettingDefaults.trimToEmpty(p.getApiKey()));
            }
        }
        List<AiProvider> out = new ArrayList<>();
        for (AiProvider p : in) {
            if (p == null) {
                continue;
            }
            String name = SettingDefaults.trimToEmpty(p.getName());
            if (name.isEmpty()) {
                throw new IllegalArgumentException("每个 AI provider 都必须有 name");
            }
            p.setName(name);
            p.setBaseUrl(SettingDefaults.trimToEmpty(p.getBaseUrl()));
            p.setModel(SettingDefaults.trimToEmpty(p.getModel()));
            String key = SettingDefaults.trimToEmpty(p.getApiKey());
            if (key.isEmpty() || key.contains(SettingDefaults.MASK)) {
                key = existing.getOrDefault(name, "");
            }
            p.setApiKey(key);
            if (p.getEnabled() == null) {
                p.setEnabled(true);
            }
            out.add(p);
        }
        return serializeProviders(out);
    }

    // ------------------------------------------------------------------
    // 内部：ai.providers 解析 / 掩码 / 序列化
    // ------------------------------------------------------------------

    private List<AiProvider> parseProviders(String json) {
        if (json == null || json.isBlank()) {
            return new ArrayList<>();
        }
        try {
            List<AiProvider> list = objectMapper.readValue(json, new TypeReference<List<AiProvider>>() {
            });
            return list == null ? new ArrayList<>() : list;
        } catch (Exception e) {
            return new ArrayList<>();
        }
    }

    private List<AiProvider> maskProviders(List<AiProvider> providers) {
        List<AiProvider> out = new ArrayList<>();
        for (AiProvider p : providers) {
            if (p == null) {
                continue;
            }
            AiProvider c = new AiProvider();
            c.setName(p.getName());
            c.setBaseUrl(p.getBaseUrl());
            c.setModel(p.getModel());
            c.setEnabled(p.getEnabled());
            c.setApiKey(SettingDefaults.mask(p.getApiKey()));
            out.add(c);
        }
        return out;
    }

    private String serializeProviders(List<AiProvider> providers) {
        try {
            return objectMapper.writeValueAsString(providers);
        } catch (Exception e) {
            throw new IllegalStateException("序列化 ai.providers 失败");
        }
    }
}
