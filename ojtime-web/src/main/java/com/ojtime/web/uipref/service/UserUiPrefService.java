package com.ojtime.web.uipref.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ojtime.web.uipref.dto.UiPrefRequest;
import com.ojtime.web.uipref.dto.UiPrefVO;
import com.ojtime.web.uipref.entity.UserUiPref;
import com.ojtime.web.uipref.mapper.UserUiPrefMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 用户界面偏好服务（192 + 184 + 186）。仅操作「当前登录用户自己」的偏好。
 *
 * <p>承载三类偏好，同表 {@code user_ui_pref}：</p>
 * <ul>
 *   <li>管理控制台卡片顺序（192 {@code adminCardOrder}）——字符串数组，最多 100 项，单元素最长 64 字符。</li>
 *   <li>在线 IDE 可调设置（184）——{@code ideFontSize}(10~32) / {@code ideFontFamily}(枚举) / {@code ideTheme}(枚举)。</li>
 *   <li>各语言代码模板（186 {@code codeTemplates}）——字符串到字符串的对象，key 为语言（cpp/python/…），value 为模板文本。</li>
 * </ul>
 *
 * <p>PUT 为<b>局部覆盖</b>语义：请求中某字段为 {@code null} 表示「不改该项」，
 * 只保存另一类偏好时不会把对方清空；非法值一律 {@link IllegalArgumentException} → 全局处理器 400。</p>
 */
@Service
public class UserUiPrefService {

    private static final Logger log = LoggerFactory.getLogger(UserUiPrefService.class);

    /** 卡片顺序上限（防脏数据） */
    private static final int MAX_ITEMS = 100;
    /** 单个卡片 path 长度上限 */
    private static final int MAX_ITEM_LEN = 64;

    /** IDE 字号默认值 */
    public static final int DEFAULT_FONT_SIZE = 13;
    private static final int MIN_FONT_SIZE = 10;
    private static final int MAX_FONT_SIZE = 32;

    /** IDE 空格（跟随默认） */
    private static final String DEFAULT_FONT_FAMILY = "";
    /**
     * 允许的等宽字体键（''=跟随默认）。
     *
     * <p>与前端 {@code stores/idePref.ts} 的 {@code FONT_FAMILY_OPTIONS} 保持一致：
     * 185 自托管字体（jetbrains / fira-code / cascadia-code / source-code-pro /
     * ibm-plex-mono / ubuntu-mono）+ 系统字体（consolas / system / courier）。改动需前后端同步。</p>
     */
    private static final Set<String> ALLOWED_FONT_FAMILIES =
            Set.of("", "jetbrains", "fira-code", "cascadia-code", "source-code-pro",
                    "ibm-plex-mono", "ubuntu-mono", "consolas", "system", "courier");

    /** 代码模板（186）：最多语言数 / 单语言键长 / 单模板文本长 */
    private static final int MAX_TEMPLATE_LANGS = 32;
    private static final int MAX_TEMPLATE_KEY_LEN = 32;
    private static final int MAX_TEMPLATE_LEN = 20000;

    /** IDE 主题默认值 */
    public static final String DEFAULT_THEME = "site";
    /** 允许的 IDE 主题 */
    private static final Set<String> ALLOWED_THEMES = Set.of("site", "light", "dark");

    /** IDE 布局默认档（190）：normal=常规 / wide=宽屏 / fullscreen=全屏 */
    public static final String DEFAULT_LAYOUT = "normal";
    /** 允许的 IDE 布局取值（190） */
    private static final Set<String> ALLOWED_LAYOUTS = Set.of("normal", "wide", "fullscreen");

    private final UserUiPrefMapper mapper;
    private final ObjectMapper objectMapper;

    public UserUiPrefService(UserUiPrefMapper mapper, ObjectMapper objectMapper) {
        this.mapper = mapper;
        this.objectMapper = objectMapper;
    }

    /** 读取当前用户全部界面偏好；无记录返回默认值。 */
    public UiPrefVO get(Long userId) {
        return toVO(mapper.selectById(userId));
    }

    /** 保存（局部覆盖 upsert）当前用户偏好：请求中为 null 的字段保持原值（新记录取默认）。 */
    public UiPrefVO save(Long userId, UiPrefRequest req) {
        UiPrefRequest r = req == null ? new UiPrefRequest() : req;
        UserUiPref existing = mapper.selectById(userId);

        // adminCardOrder：非 null 才更新（校验后序列化）
        String orderJson = existing == null ? "[]" : normalize(existing.getAdminCardOrder());
        List<String> order;
        if (r.getAdminCardOrder() != null) {
            order = validateOrder(r.getAdminCardOrder());
            orderJson = serialize(order);
        } else {
            order = parse(orderJson);
        }

        // IDE 字号
        Integer fontSize = existing == null ? DEFAULT_FONT_SIZE
                : (existing.getIdeFontSize() == null ? DEFAULT_FONT_SIZE : existing.getIdeFontSize());
        if (r.getIdeFontSize() != null) {
            fontSize = validateFontSize(r.getIdeFontSize());
        }

        // IDE 字体
        String fontFamily = existing == null ? DEFAULT_FONT_FAMILY
                : normalizeFamily(existing.getIdeFontFamily());
        if (r.getIdeFontFamily() != null) {
            fontFamily = validateFontFamily(r.getIdeFontFamily());
        }

        // IDE 主题
        String theme = existing == null ? DEFAULT_THEME : normalizeTheme(existing.getIdeTheme());
        if (r.getIdeTheme() != null) {
            theme = validateTheme(r.getIdeTheme());
        }

        // IDE 布局档位（190）
        String layout = existing == null ? DEFAULT_LAYOUT : normalizeLayout(existing.getIdeLayout());
        if (r.getIdeLayout() != null) {
            layout = validateLayout(r.getIdeLayout());
        }

        // 代码模板（186）：非 null 才更新（校验后序列化）
        Map<String, String> templates = parseTemplates(existing == null ? null : existing.getCodeTemplates());
        if (r.getCodeTemplates() != null) {
            templates = validateTemplates(r.getCodeTemplates());
        }
        String templatesJson = serializeTemplates(templates);

        if (existing == null) {
            UserUiPref row = new UserUiPref();
            row.setUserId(userId);
            row.setAdminCardOrder(orderJson);
            row.setIdeFontSize(fontSize);
            row.setIdeFontFamily(fontFamily);
            row.setIdeTheme(theme);
            row.setIdeLayout(layout);
            row.setCodeTemplates(templatesJson);
            row.setUpdatedAt(OffsetDateTime.now());
            mapper.insert(row);
        } else {
            existing.setAdminCardOrder(orderJson);
            existing.setIdeFontSize(fontSize);
            existing.setIdeFontFamily(fontFamily);
            existing.setIdeTheme(theme);
            existing.setIdeLayout(layout);
            existing.setCodeTemplates(templatesJson);
            existing.setUpdatedAt(OffsetDateTime.now());
            mapper.updateById(existing);
        }
        return new UiPrefVO(order, fontSize, fontFamily, theme, layout, templates);
    }

    // ------------------------------------------------------------------ 组装 / 规范化

    private UiPrefVO toVO(UserUiPref row) {
        if (row == null) {
            return new UiPrefVO(Collections.emptyList(), DEFAULT_FONT_SIZE, DEFAULT_FONT_FAMILY, DEFAULT_THEME,
                    DEFAULT_LAYOUT, Collections.emptyMap());
        }
        Integer fontSize = row.getIdeFontSize() == null ? DEFAULT_FONT_SIZE : row.getIdeFontSize();
        return new UiPrefVO(
                parse(row.getAdminCardOrder()),
                fontSize,
                normalizeFamily(row.getIdeFontFamily()),
                normalizeTheme(row.getIdeTheme()),
                normalizeLayout(row.getIdeLayout()),
                parseTemplates(row.getCodeTemplates()));
    }

    /** 存量 JSON 规范化：null/空白 → "[]"。 */
    private String normalize(String json) {
        return (json == null || json.isBlank()) ? "[]" : json;
    }

    private String normalizeFamily(String v) {
        return (v == null || !ALLOWED_FONT_FAMILIES.contains(v)) ? DEFAULT_FONT_FAMILY : v;
    }

    private String normalizeTheme(String v) {
        return (v == null || !ALLOWED_THEMES.contains(v)) ? DEFAULT_THEME : v;
    }

    private String normalizeLayout(String v) {
        return (v == null || !ALLOWED_LAYOUTS.contains(v)) ? DEFAULT_LAYOUT : v;
    }

    // ------------------------------------------------------------------ 校验

    /** 校验并规范化管理卡片顺序：必须是字符串数组、长度受限。 */
    private List<String> validateOrder(Object raw) {
        if (raw == null) {
            throw new IllegalArgumentException("adminCardOrder 不能为空");
        }
        if (!(raw instanceof List<?> list)) {
            throw new IllegalArgumentException("adminCardOrder 必须是字符串数组");
        }
        if (list.size() > MAX_ITEMS) {
            throw new IllegalArgumentException("卡片顺序最多 " + MAX_ITEMS + " 项");
        }
        List<String> out = new ArrayList<>(list.size());
        for (Object o : list) {
            if (!(o instanceof String s)) {
                throw new IllegalArgumentException("卡片顺序元素必须是字符串");
            }
            if (s.length() > MAX_ITEM_LEN) {
                throw new IllegalArgumentException("单个卡片标识最长 " + MAX_ITEM_LEN + " 字符");
            }
            if (!out.contains(s)) {
                out.add(s);
            }
        }
        return out;
    }

    /** 校验字号：接受数字或数字字符串，必须在 10~32。 */
    private int validateFontSize(Object raw) {
        int n;
        if (raw instanceof Number num) {
            n = num.intValue();
            if (num.doubleValue() != n) {
                throw new IllegalArgumentException("字号必须是整数");
            }
        } else if (raw instanceof String s) {
            try {
                n = Integer.parseInt(s.trim());
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("字号必须是整数");
            }
        } else {
            throw new IllegalArgumentException("字号必须是整数");
        }
        if (n < MIN_FONT_SIZE || n > MAX_FONT_SIZE) {
            throw new IllegalArgumentException("字号必须在 " + MIN_FONT_SIZE + "~" + MAX_FONT_SIZE + " 之间");
        }
        return n;
    }

    private String validateFontFamily(String raw) {
        String v = raw.trim();
        if (!ALLOWED_FONT_FAMILIES.contains(v)) {
            throw new IllegalArgumentException("字体取值非法");
        }
        return v;
    }

    private String validateTheme(String raw) {
        String v = raw.trim();
        if (!ALLOWED_THEMES.contains(v)) {
            throw new IllegalArgumentException("主题取值非法");
        }
        return v;
    }

    private String validateLayout(String raw) {
        String v = raw.trim();
        if (!ALLOWED_LAYOUTS.contains(v)) {
            throw new IllegalArgumentException("布局取值非法（仅 normal / wide / fullscreen）");
        }
        return v;
    }

    // ------------------------------------------------------------------ JSON

    /** 解析存量 JSON；脏数据 fail-open 返回空数组（不 500）。 */
    private List<String> parse(String json) {
        if (json == null || json.isBlank()) {
            return Collections.emptyList();
        }
        try {
            List<String> list = objectMapper.readValue(json, new TypeReference<List<String>>() {
            });
            return list == null ? Collections.emptyList() : list;
        } catch (Exception e) {
            log.warn("用户界面偏好 JSON 解析失败，按空处理: {}", e.toString());
            return Collections.emptyList();
        }
    }

    private String serialize(List<String> order) {
        try {
            return objectMapper.writeValueAsString(order);
        } catch (Exception e) {
            // 正常情况下不可达（List<String> 一定能序列化），保底返回空数组
            log.warn("用户界面偏好 JSON 序列化失败: {}", e.toString());
            return "[]";
        }
    }

    // ------------------------------------------------------------------ 代码模板（186）

    /**
     * 校验并规范化代码模板：必须是「字符串 → 字符串」的对象。
     * 语言键非空、最长 {@value #MAX_TEMPLATE_KEY_LEN}；模板文本最长 {@value #MAX_TEMPLATE_LEN}；
     * 最多 {@value #MAX_TEMPLATE_LANGS} 个语言。非法 → 400。
     */
    private Map<String, String> validateTemplates(Object raw) {
        if (!(raw instanceof Map<?, ?> map)) {
            throw new IllegalArgumentException("codeTemplates 必须是对象（语言 → 模板）");
        }
        if (map.size() > MAX_TEMPLATE_LANGS) {
            throw new IllegalArgumentException("代码模板最多 " + MAX_TEMPLATE_LANGS + " 个语言");
        }
        Map<String, String> out = new LinkedHashMap<>();
        for (Map.Entry<?, ?> e : map.entrySet()) {
            if (!(e.getKey() instanceof String lang)) {
                throw new IllegalArgumentException("代码模板的语言键必须是字符串");
            }
            String key = lang.trim();
            if (key.isEmpty()) {
                throw new IllegalArgumentException("代码模板的语言键不能为空");
            }
            if (key.length() > MAX_TEMPLATE_KEY_LEN) {
                throw new IllegalArgumentException("语言键最长 " + MAX_TEMPLATE_KEY_LEN + " 字符");
            }
            Object v = e.getValue();
            if (v != null && !(v instanceof String)) {
                throw new IllegalArgumentException("代码模板内容必须是字符串");
            }
            String text = v == null ? "" : (String) v;
            if (text.length() > MAX_TEMPLATE_LEN) {
                throw new IllegalArgumentException("单个语言模板最长 " + MAX_TEMPLATE_LEN + " 字符");
            }
            out.put(key, text);
        }
        return out;
    }

    /** 解析存量代码模板 JSON；脏数据 fail-open 返回空 map（不 500）。 */
    private Map<String, String> parseTemplates(String json) {
        if (json == null || json.isBlank()) {
            return new LinkedHashMap<>();
        }
        try {
            Map<String, String> map = objectMapper.readValue(json, new TypeReference<Map<String, String>>() {
            });
            return map == null ? new LinkedHashMap<>() : map;
        } catch (Exception e) {
            log.warn("用户代码模板 JSON 解析失败，按空处理: {}", e.toString());
            return new LinkedHashMap<>();
        }
    }

    private String serializeTemplates(Map<String, String> templates) {
        try {
            return objectMapper.writeValueAsString(templates);
        } catch (Exception e) {
            log.warn("用户代码模板 JSON 序列化失败: {}", e.toString());
            return "{}";
        }
    }
}
