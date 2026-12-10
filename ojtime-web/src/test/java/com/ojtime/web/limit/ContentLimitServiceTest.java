package com.ojtime.web.limit;

import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.setting.SystemSetting;
import com.ojtime.web.setting.mapper.SystemSettingMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 字数限制（{@link LimitSettings} + {@link ContentLimitService}）单测：
 * 各场景判定（=上限放行 / 超 1 字拦 / 空 null 放行）、默认值、改设置后生效、
 * fail-open、豁免开关。
 */
class ContentLimitServiceTest {

    private final Map<String, String> store = new HashMap<>();
    private SystemSettingMapper mapper;
    private LimitSettings settings;

    @BeforeEach
    void setUp() {
        mapper = mock(SystemSettingMapper.class);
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
        settings = new LimitSettings(mapper);
        ContentLimitService.setSettingsForTest(settings);
        SecurityContextHolder.clearContext();
    }

    @AfterEach
    void tearDown() {
        ContentLimitService.setSettingsForTest(null);
        SecurityContextHolder.clearContext();
    }

    private void auth(Set<String> perms) {
        CurrentUser cu = new CurrentUser(1L, "tester", 0, 0, perms);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(cu, null, List.of()));
    }

    private static String chars(int n) {
        return "x".repeat(n);
    }

    // ---------------- 判定：恰好上限 = 放行；超 1 字 = 拦；空 / null = 放行 ----------------

    @Test
    void nullOrEmptyAlwaysPass() {
        assertThatCode(() -> ContentLimitService.check(LimitSettings.DISCUSSION_CONTENT, null))
                .doesNotThrowAnyException();
        assertThatCode(() -> ContentLimitService.check(LimitSettings.DISCUSSION_CONTENT, ""))
                .doesNotThrowAnyException();
    }

    @Test
    void exactlyAtLimitPasses_oneOverThrows() {
        int max = LimitSettings.defaultOf(LimitSettings.DISCUSSION_CONTENT); // 30000
        assertThatCode(() -> ContentLimitService.check(LimitSettings.DISCUSSION_CONTENT, chars(max)))
                .doesNotThrowAnyException();
        assertThatThrownBy(() -> ContentLimitService.check(LimitSettings.DISCUSSION_CONTENT, chars(max + 1)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("内容超出字数上限")
                .hasMessageContaining(String.valueOf(max));
    }

    @Test
    void everyScenarioDefaultEnforced() {
        for (Map.Entry<String, Integer> e : LimitSettings.defaults().entrySet()) {
            String key = e.getKey();
            int max = e.getValue();
            assertThatCode(() -> ContentLimitService.check(key, chars(max)))
                    .as("恰好上限应放行: %s", key)
                    .doesNotThrowAnyException();
            assertThatThrownBy(() -> ContentLimitService.check(key, chars(max + 1)))
                    .as("超 1 字应拦截: %s", key)
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining(String.valueOf(max));
        }
    }

    @Test
    void unknownKeyIsUnlimited() {
        assertThatCode(() -> ContentLimitService.check("limit.not.exists", chars(1_000_000)))
                .doesNotThrowAnyException();
    }

    @Test
    void codeLimitSeparateAndDefault65536() {
        assertThat(LimitSettings.defaultOf(LimitSettings.RECORD_CODE)).isEqualTo(65536);
        assertThatCode(() -> ContentLimitService.check(LimitSettings.RECORD_CODE, chars(65536)))
                .doesNotThrowAnyException();
        assertThatThrownBy(() -> ContentLimitService.check(LimitSettings.RECORD_CODE, chars(65537)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("65536");
    }

    // ---------------- 设置读写 / 改后生效 ----------------

    @Test
    void defaultsWhenNothingConfigured() {
        Map<String, Integer> load = settings.load();
        assertThat(load).hasSize(LimitSettings.defaults().size());
        assertThat(load.get(LimitSettings.DISCUSSION_TITLE)).isEqualTo(100);
        assertThat(load.get(LimitSettings.PROBLEM_CONTENT)).isEqualTo(100000);
        assertThat(settings.exemptStaff()).isFalse();
    }

    @Test
    void updateThenLimitTakesEffect() {
        auth(Set.of(PermKeys.SYSTEM_SETTING));
        Map<String, String> res = settings.update(Map.of(
                LimitSettings.DISCUSSION_TITLE, "5",
                LimitSettings.EXEMPT_STAFF, "true"));
        assertThat(res.get(LimitSettings.DISCUSSION_TITLE)).isEqualTo("5");
        assertThat(res.get(LimitSettings.EXEMPT_STAFF)).isEqualTo("true");
        assertThat(settings.limit(LimitSettings.DISCUSSION_TITLE)).isEqualTo(5);
        assertThat(settings.exemptStaff()).isTrue();
        // 生效：6 字超限
        assertThatCode(() -> ContentLimitService.check(LimitSettings.DISCUSSION_TITLE, chars(5)))
                .doesNotThrowAnyException();
        assertThatThrownBy(() -> ContentLimitService.check(LimitSettings.DISCUSSION_TITLE, chars(6)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void updateRejectsInvalidValues() {
        auth(Set.of(PermKeys.SYSTEM_SETTING));
        assertThatThrownBy(() -> settings.update(Map.of(LimitSettings.DISCUSSION_TITLE, "0")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> settings.update(Map.of(LimitSettings.DISCUSSION_TITLE, "abc")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> settings.update(Map.of(LimitSettings.EXEMPT_STAFF, "maybe")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> settings.update(Map.of("limit.not.exists", "10")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("不允许的配置项");
        assertThatThrownBy(() -> settings.update(Map.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void updateRequiresPermission() {
        auth(Set.of(PermKeys.DISCUSS_POST)); // 学生
        assertThatThrownBy(() -> settings.update(Map.of(LimitSettings.DISCUSSION_TITLE, "5")))
                .isInstanceOf(AccessDeniedException.class);
    }

    // ---------------- 豁免开关 ----------------

    @Test
    void exemptStaffDefaultFalse_staffStillLimited() {
        auth(Set.of(PermKeys.DISCUSS_MODERATE)); // 教师级
        assertThatThrownBy(() -> ContentLimitService.check(LimitSettings.DISCUSSION_CONTENT, chars(30001)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void exemptStaffTrue_staffExemptStudentStillLimited() {
        store.put(LimitSettings.EXEMPT_STAFF, "true");
        // 教师豁免
        auth(Set.of(PermKeys.DISCUSS_MODERATE));
        assertThatCode(() -> ContentLimitService.check(LimitSettings.DISCUSSION_CONTENT, chars(99999)))
                .doesNotThrowAnyException();
        // 学生仍受限
        auth(Set.of(PermKeys.DISCUSS_POST));
        assertThatThrownBy(() -> ContentLimitService.check(LimitSettings.DISCUSSION_CONTENT, chars(30001)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    // ---------------- fail-open ----------------

    @Test
    void notWired_allowsEverything() {
        ContentLimitService.setSettingsForTest(null);
        assertThatCode(() -> ContentLimitService.check(LimitSettings.DISCUSSION_TITLE, chars(999999)))
                .doesNotThrowAnyException();
    }

    @Test
    void mapperErrorFallsBackToDefaultWithoutCrash() {
        SystemSettingMapper boom = mock(SystemSettingMapper.class);
        when(boom.selectById(anyString())).thenThrow(new RuntimeException("db down"));
        LimitSettings broken = new LimitSettings(boom);
        ContentLimitService.setSettingsForTest(broken);
        // 读取失败 → 退回默认值，不抛内部异常；默认值内的正常内容正常放行
        assertThatCode(() -> ContentLimitService.check(LimitSettings.DISCUSSION_CONTENT, chars(100)))
                .doesNotThrowAnyException();
        // 仍按默认上限约束（这是兜底默认，不是限流器报错）
        assertThatThrownBy(() -> ContentLimitService.check(LimitSettings.DISCUSSION_CONTENT, chars(30001)))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
