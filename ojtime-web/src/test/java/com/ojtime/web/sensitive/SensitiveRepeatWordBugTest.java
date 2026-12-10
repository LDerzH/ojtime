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

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 回归：词库中「含重复相邻字符」的词（如 你冯s翘翘了）此前无法命中。
 * 根因：build() 用 cfg.normalize()（仅繁简）归一化词库，而匹配用 cfg.normalizeOptions()
 * （繁简+符号+emoji+重复压缩）归一化输入，二者不一致 → 词 6 字 vs 文本 5 字，漏匹配。
 */
class SensitiveRepeatWordBugTest {

    private SensitiveWordMapper wordMapper;
    private SensitiveSettings settings;
    private SensitiveWordService service;

    private static final SensitiveSettings.Cfg CFG = new SensitiveSettings.Cfg(
            true, "block", 1800, 3, Set.of("post"), true, 1440, true, false,
            true, true, true, true);

    @BeforeEach
    void setUp() {
        wordMapper = mock(SensitiveWordMapper.class);
        settings = mock(SensitiveSettings.class);
        service = new SensitiveWordService(wordMapper, mock(SensitiveAllowWordMapper.class),
                mock(SensitiveHitLogMapper.class), mock(SensitiveWordLogMapper.class),
                settings, mock(SensitiveEnforcer.class),
                mock(UserMapper.class), mock(RolePermissionResolver.class));
        when(settings.load()).thenReturn(CFG);
    }

    private static SensitiveWord word(String w, int level) {
        SensitiveWord s = new SensitiveWord();
        s.setId(5L);
        s.setWord(w);
        s.setLevel(level);
        s.setEnabled(true);
        return s;
    }

    @Test
    void normalizeWordAndInputMustAgree() {
        String wordNorm = SensitiveNormalizer.normalize("你冯s翘翘了", CFG.normalizeOptions()).text();
        String inputNorm = SensitiveNormalizer.normalize("你冯s翘翘了", CFG.normalizeOptions()).text();
        assertThat(wordNorm).isEqualTo(inputNorm);
        assertThat(wordNorm).isEqualTo("你冯s翘了");
    }

    @Test
    void repeatedCharWordBlocks_level3() {
        when(wordMapper.selectList(any())).thenReturn(List.of(word("你冯s翘翘了", 3)));
        service.invalidate();
        assertThatThrownBy(() -> service.checkOrThrow(815L, "discussion_reply", "你冯s翘翘了"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("已拦截");
    }

    @Test
    void repeatedCharWordBlocks_level2() {
        when(wordMapper.selectList(any())).thenReturn(List.of(word("你冯s翘翘了", 2)));
        service.invalidate();
        assertThatThrownBy(() -> service.checkOrThrow(815L, "discussion_reply", "你冯s翘翘了"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
