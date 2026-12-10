package com.ojtime.web.ai.task;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ojtime.web.setting.SystemSettingService;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * AI 服务商路由配置（{@code ai.taskRouting}）。
 *
 * <p>允许把不同用途的 AI 请求路由到不同的 provider；未配置时返回 null，
 * 由调用方回落到默认 provider 列表（顺序即优先级 + failover）。</p>
 */
@Service
public class AiTaskSettings {

    /** 路由配置键（JSON：{"用途":"provider名"}）。 */
    public static final String KEY_ROUTING = "ai.taskRouting";

    private final SystemSettingService settingService;
    private final ObjectMapper objectMapper;

    public AiTaskSettings(SystemSettingService settingService, ObjectMapper objectMapper) {
        this.settingService = settingService;
        this.objectMapper = objectMapper;
    }

    private String raw(String key) {
        try {
            return settingService.getRaw(key);
        } catch (Exception e) {
            return null;
        }
    }

    /** 路由表（未配置返回空表）。 */
    public Map<String, String> taskRouting() {
        String json = raw(KEY_ROUTING);
        if (json == null || json.isBlank()) {
            return new LinkedHashMap<>();
        }
        try {
            Map<String, String> m = objectMapper.readValue(json, new TypeReference<Map<String, String>>() {
            });
            return m == null ? new LinkedHashMap<>() : m;
        } catch (Exception e) {
            return new LinkedHashMap<>();
        }
    }

    /** 指定用途路由到的 provider 名（无则 null）。 */
    public String routedProvider(String taskType) {
        if (taskType == null) {
            return null;
        }
        return taskRouting().get(taskType);
    }
}
