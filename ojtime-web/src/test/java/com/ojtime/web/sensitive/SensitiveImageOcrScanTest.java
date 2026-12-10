package com.ojtime.web.sensitive;

import com.ojtime.web.record.mapper.UserMapper;
import com.ojtime.web.role.RolePermissionResolver;
import com.ojtime.web.sensitive.entity.SensitiveWord;
import com.ojtime.web.sensitive.mapper.SensitiveAllowWordMapper;
import com.ojtime.web.sensitive.mapper.SensitiveHitLogMapper;
import com.ojtime.web.sensitive.mapper.SensitiveWordLogMapper;
import com.ojtime.web.sensitive.mapper.SensitiveWordMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@link SensitiveWordService#scanImageText} 单测：图片 OCR 文字命中（非抛异常版）→ 记日志（source=image） /
 * 关闭跳过 / 无命中不落库。
 */
class SensitiveImageOcrScanTest {

    private SensitiveWordMapper wordMapper;
    private SensitiveSettings settings;
    private SensitiveEnforcer enforcer;
    private SensitiveWordService service;

    @BeforeEach
    void setUp() {
        wordMapper = mock(SensitiveWordMapper.class);
        settings = mock(SensitiveSettings.class);
        enforcer = mock(SensitiveEnforcer.class);
        service = new SensitiveWordService(wordMapper, mock(SensitiveAllowWordMapper.class),
                mock(SensitiveHitLogMapper.class), mock(SensitiveWordLogMapper.class),
                settings, enforcer, mock(UserMapper.class), mock(RolePermissionResolver.class));
    }

    private static SensitiveSettings.Cfg cfg(boolean enabled) {
        // exemptStaff=false：避免触发豁免查询
        return new SensitiveSettings.Cfg(enabled, "block", 1800, 3,
                Set.of("post", "solution", "pm"), true, 1440, true, false,
                true, true, true, true);
    }

    private static SensitiveWord word(String w, int level) {
        SensitiveWord s = new SensitiveWord();
        s.setId(1L);
        s.setWord(w);
        s.setLevel(level);
        s.setEnabled(true);
        return s;
    }

    @Test
    void imageHitIsRecordedWithImageSource() {
        when(settings.load()).thenReturn(cfg(true));
        when(wordMapper.selectList(any())).thenReturn(List.of(word("违禁词", 2)));
        List<SensitiveEnforcer.Hit> hits = service.scanImageText(5L, "file", "x违禁词y");
        assertThat(hits).isNotEmpty();
        ArgumentCaptor<Boolean> blocked = ArgumentCaptor.forClass(Boolean.class);
        ArgumentCaptor<Boolean> hard = ArgumentCaptor.forClass(Boolean.class);
        ArgumentCaptor<String> source = ArgumentCaptor.forClass(String.class);
        verify(enforcer).recordAndEnforce(eq(5L), eq("file"), anyString(), any(), any(),
                blocked.capture(), hard.capture(), source.capture());
        assertThat(blocked.getValue()).isTrue();
        assertThat(hard.getValue()).isFalse();
        assertThat(source.getValue()).isEqualTo("image");
    }

    @Test
    void imageLevel3IsHard() {
        when(settings.load()).thenReturn(cfg(true));
        when(wordMapper.selectList(any())).thenReturn(List.of(word("硬词", 3)));
        service.scanImageText(5L, "myfile", "含硬词");
        ArgumentCaptor<Boolean> hard = ArgumentCaptor.forClass(Boolean.class);
        verify(enforcer).recordAndEnforce(eq(5L), eq("myfile"), any(), any(), any(),
                anyBoolean(), hard.capture(), eq("image"));
        assertThat(hard.getValue()).isTrue();
    }

    @Test
    void disabledSkipsEverything() {
        when(settings.load()).thenReturn(cfg(false));
        List<SensitiveEnforcer.Hit> hits = service.scanImageText(5L, "file", "违禁词");
        assertThat(hits).isEmpty();
        verify(enforcer, never()).recordAndEnforce(any(), any(), any(), any(), any(),
                anyBoolean(), anyBoolean(), anyString());
    }

    @Test
    void noMatchDoesNotPersist() {
        when(settings.load()).thenReturn(cfg(true));
        when(wordMapper.selectList(any())).thenReturn(List.of(word("违禁词", 2)));
        List<SensitiveEnforcer.Hit> hits = service.scanImageText(5L, "file", "今天天气不错");
        assertThat(hits).isEmpty();
        verify(enforcer, never()).recordAndEnforce(any(), any(), any(), any(), any(),
                anyBoolean(), anyBoolean(), anyString());
    }

    @Test
    void blankTextShortCircuits() {
        List<SensitiveEnforcer.Hit> hits = service.scanImageText(5L, "file", "   ");
        assertThat(hits).isEmpty();
        verify(enforcer, never()).recordAndEnforce(any(), any(), any(), any(), any(),
                anyBoolean(), anyBoolean(), anyString());
    }
}
