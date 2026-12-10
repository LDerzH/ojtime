package com.ojtime.web.ratelimit;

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
 * 限流策略配置（{@link RateLimitSettings}）单测：默认值 / 读写 / 校验 / 非法键。
 */
class RateLimitSettingsTest {

    private final Map<String, String> store = new HashMap<>();
    private RateLimitSettings settings;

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
        settings = new RateLimitSettings(mapper);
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
        RateLimitSettings.Cfg c = settings.load();
        assertThat(c.enabled()).isTrue();
        assertThat(c.exemptStaff()).isTrue();
        assertThat(c.onSensitiveEnabled()).isTrue();
        assertThat(c.onSensitiveDurationMinutes()).isEqualTo(10);
        assertThat(c.onSensitiveScopes()).containsExactlyInAnyOrder("post", "pm", "record", "upload");
        assertThat(c.forScope("post").enabled()).isTrue();
        assertThat(c.forScope("post").windowSeconds()).isEqualTo(60);
        assertThat(c.forScope("post").max()).isEqualTo(10);
        assertThat(c.forScope("record").max()).isEqualTo(20);
        assertThat(c.forScope("upload").max()).isEqualTo(20);
    }

    @Test
    void readAllCoversEveryKey() {
        Map<String, String> m = settings.readAll();
        assertThat(m).containsKeys(
                RateLimitSettings.KEY_ENABLED,
                RateLimitSettings.KEY_EXEMPT_STAFF,
                RateLimitSettings.KEY_ON_SENSITIVE_ENABLED,
                RateLimitSettings.KEY_ON_SENSITIVE_DURATION,
                RateLimitSettings.KEY_ON_SENSITIVE_SCOPES);
        for (String scope : RateScope.ALL) {
            assertThat(m).containsKeys(
                    RateLimitSettings.keyEnabled(scope),
                    RateLimitSettings.keyWindow(scope),
                    RateLimitSettings.keyMax(scope));
        }
    }

    @Test
    void updatePersistsAndReloads() {
        settings.update(Map.of(
                RateLimitSettings.KEY_ON_SENSITIVE_DURATION, "30",
                RateLimitSettings.KEY_ON_SENSITIVE_SCOPES, "post,pm",
                RateLimitSettings.keyMax("post"), "5",
                RateLimitSettings.keyWindow("post"), "120",
                RateLimitSettings.keyEnabled("pm"), "false",
                RateLimitSettings.KEY_ENABLED, "true"));
        RateLimitSettings.Cfg c = settings.load();
        assertThat(c.onSensitiveDurationMinutes()).isEqualTo(30);
        assertThat(c.onSensitiveScopes()).containsExactlyInAnyOrder("post", "pm");
        assertThat(c.forScope("post").max()).isEqualTo(5);
        assertThat(c.forScope("post").windowSeconds()).isEqualTo(120);
        assertThat(c.forScope("pm").enabled()).isFalse();
    }

    @Test
    void unknownKeyRejected() {
        assertThatThrownBy(() -> settings.update(Map.of("rate.whatever", "1")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void unknownScopeRejected() {
        assertThatThrownBy(() -> settings.update(Map.of("rate.solution.max", "5")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void nonBoolRejected() {
        assertThatThrownBy(() -> settings.update(Map.of(RateLimitSettings.KEY_ENABLED, "maybe")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void outOfRangeRejected() {
        assertThatThrownBy(() -> settings.update(Map.of(RateLimitSettings.keyMax("post"), "0")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> settings.update(Map.of(RateLimitSettings.keyWindow("post"), "999999")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void emptyScopeRejected() {
        assertThatThrownBy(() -> settings.update(Map.of(RateLimitSettings.KEY_ON_SENSITIVE_SCOPES, " ")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void keywordAndBadNumberUseDefaultsOnLoad() {
        store.put(RateLimitSettings.keyMax("post"), "not-a-number");
        store.put(RateLimitSettings.KEY_ENABLED, "");
        assertThat(settings.load().forScope("post").max()).isEqualTo(10);
        assertThat(settings.load().enabled()).isTrue();
    }
}
