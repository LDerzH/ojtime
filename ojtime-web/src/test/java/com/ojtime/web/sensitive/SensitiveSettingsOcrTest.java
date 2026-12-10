package com.ojtime.web.sensitive;

import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.setting.SystemSetting;
import com.ojtime.web.setting.mapper.SystemSettingMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 图片审核配置（{@link SensitiveSettings} OCR 部分）单测：默认值 / 打码 / 读改 / 留空不改 / 校验。
 */
class SensitiveSettingsOcrTest {

    private final Map<String, String> store = new HashMap<>();
    private SensitiveSettings settings;

    @BeforeEach
    void setUp() {
        SystemSettingMapper mapper = mock(SystemSettingMapper.class);
        when(mapper.selectById(anyString())).thenAnswer(inv -> {
            String k = inv.getArgument(0);
            String v = store.get(k);
            if (v == null) {
                return null;
            }
            SystemSetting s = new SystemSetting();
            s.setKey(k);
            s.setValue(v);
            return s;
        });
        when(mapper.insert(any(SystemSetting.class))).thenAnswer(inv -> {
            SystemSetting s = inv.getArgument(0);
            store.put(s.getKey(), s.getValue());
            return 1;
        });
        when(mapper.updateById(any(SystemSetting.class))).thenAnswer(inv -> {
            SystemSetting s = inv.getArgument(0);
            store.put(s.getKey(), s.getValue());
            return 1;
        });
        settings = new SensitiveSettings(mapper);
        CurrentUser cu = new CurrentUser(1L, "admin", 100, 0, Set.of(PermKeys.SENSITIVE_MANAGE));
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(cu, null, List.of()));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void defaultsWhenUnset() {
        SensitiveSettings.OcrCfg c = settings.loadOcr();
        assertThat(c.enabled()).isTrue();
        assertThat(c.provider()).isEqualTo("ark");
        assertThat(c.baseUrl()).isEqualTo("https://ark.cn-beijing.volces.com/api/v3");
        assertThat(c.model()).isEqualTo("doubao-seed-2-0-lite-260428");
        assertThat(c.timeoutMs()).isEqualTo(5000);
        assertThat(c.prompt()).isEqualTo("识别图中所有文字，原样输出");
        assertThat(c.usable()).isFalse(); // 未配 key
    }

    @Test
    void readMasksApiKey() {
        store.put(SensitiveSettings.KEY_OCR_API_KEY, "eed925cf-4daa-4aef-9385-531e786e535e");
        Map<String, String> m = settings.readOcr();
        assertThat(m.get(SensitiveSettings.KEY_OCR_API_KEY)).isEqualTo("****535e");
    }

    @Test
    void updateStoresPlainKeyAndReadMasks() {
        settings.updateOcr(Map.of(SensitiveSettings.KEY_OCR_API_KEY, "abcd1234-xyz9"));
        assertThat(store.get(SensitiveSettings.KEY_OCR_API_KEY)).isEqualTo("abcd1234-xyz9");
        assertThat(settings.readOcr().get(SensitiveSettings.KEY_OCR_API_KEY)).isEqualTo("****xyz9");
    }

    @Test
    void blankApiKeyDoesNotOverwrite() {
        store.put(SensitiveSettings.KEY_OCR_API_KEY, "keepme-1234");
        settings.updateOcr(Map.of(SensitiveSettings.KEY_OCR_API_KEY, ""));
        assertThat(store.get(SensitiveSettings.KEY_OCR_API_KEY)).isEqualTo("keepme-1234");
    }

    @Test
    void maskedApiKeyRoundTripDoesNotOverwrite() {
        store.put(SensitiveSettings.KEY_OCR_API_KEY, "keepme-1234");
        settings.updateOcr(Map.of(SensitiveSettings.KEY_OCR_API_KEY, "****1234"));
        assertThat(store.get(SensitiveSettings.KEY_OCR_API_KEY)).isEqualTo("keepme-1234");
    }

    @Test
    void updateOtherFieldsKeepsKey() {
        store.put(SensitiveSettings.KEY_OCR_API_KEY, "keepme-1234");
        settings.updateOcr(Map.of(
                SensitiveSettings.KEY_OCR_MODEL, "doubao-seed-2-1-pro-260915",
                SensitiveSettings.KEY_OCR_TIMEOUT, "8000"));
        assertThat(store.get(SensitiveSettings.KEY_OCR_API_KEY)).isEqualTo("keepme-1234");
        assertThat(store.get(SensitiveSettings.KEY_OCR_MODEL)).isEqualTo("doubao-seed-2-1-pro-260915");
        assertThat(store.get(SensitiveSettings.KEY_OCR_TIMEOUT)).isEqualTo("8000");
    }

    @Test
    void invalidBaseUrlRejected() {
        assertThatThrownBy(() -> settings.updateOcr(Map.of(SensitiveSettings.KEY_OCR_BASE_URL, "ftp://x")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void unknownKeyRejected() {
        assertThatThrownBy(() -> settings.updateOcr(Map.of("sensitive.ocr.whatever", "x")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void maskKeyEdgeCases() {
        assertThat(SensitiveSettings.maskKey("")).isEmpty();
        assertThat(SensitiveSettings.maskKey(null)).isEmpty();
        assertThat(SensitiveSettings.maskKey("abc")).isEqualTo("****");
        assertThat(SensitiveSettings.maskKey("abcdefgh")).isEqualTo("****efgh");
    }
}
