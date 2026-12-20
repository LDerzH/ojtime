package com.ojtime.web.sensitive;

import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.record.mapper.UserMapper;
import com.ojtime.web.role.RolePermissionResolver;
import com.ojtime.web.sensitive.entity.SensitiveAllowWord;
import com.ojtime.web.sensitive.entity.SensitiveWord;
import com.ojtime.web.sensitive.mapper.SensitiveAllowWordMapper;
import com.ojtime.web.sensitive.mapper.SensitiveHitLogMapper;
import com.ojtime.web.sensitive.mapper.SensitiveWordLogMapper;
import com.ojtime.web.sensitive.mapper.SensitiveWordMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@link SensitiveWordService#checkOrThrow} 单测（分级 / 阈值入口；处罚细节见
 * {@link SensitiveEnforcerTest}）。
 */
class SensitiveWordServiceTest {

    private SensitiveWordMapper wordMapper;
    private SensitiveAllowWordMapper allowMapper;
    private SensitiveHitLogMapper hitMapper;
    private SensitiveSettings settings;
    private SensitiveEnforcer enforcer;
    private RolePermissionResolver permissionResolver;
    private SensitiveWordService service;

    @BeforeEach
    void setUp() {
        wordMapper = mock(SensitiveWordMapper.class);
        allowMapper = mock(SensitiveAllowWordMapper.class);
        hitMapper = mock(SensitiveHitLogMapper.class);
        settings = mock(SensitiveSettings.class);
        enforcer = mock(SensitiveEnforcer.class);
        permissionResolver = mock(RolePermissionResolver.class);
        service = new SensitiveWordService(wordMapper, allowMapper, hitMapper, mock(SensitiveWordLogMapper.class),
                settings, enforcer, mock(UserMapper.class), permissionResolver);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private void setAdminAuth() {
        CurrentUser cu = new CurrentUser(1L, "admin", 100, 0, Set.of(PermKeys.SENSITIVE_MANAGE));
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(cu, null, List.of()));
    }

    private static SensitiveWord word(String w, int level) {
        SensitiveWord s = new SensitiveWord();
        s.setId(1L);
        s.setWord(w);
        s.setLevel(level);
        s.setEnabled(true);
        return s;
    }

    private static SensitiveAllowWord allow(String w) {
        SensitiveAllowWord a = new SensitiveAllowWord();
        a.setId(1L);
        a.setWord(w);
        return a;
    }

    private static SensitiveSettings.Cfg cfg(boolean enabled, String action, boolean exemptStaff) {
        return new SensitiveSettings.Cfg(enabled, action, 1800, 3,
                Set.of("post", "solution", "pm"), true, 1440, true, exemptStaff,
                true, true, true, true);
    }

    /** 变体开关可控的配置。 */
    private static SensitiveSettings.Cfg cfgV(boolean norm, boolean py, boolean sym,
                                             boolean emoji, boolean collapse) {
        return new SensitiveSettings.Cfg(true, "block", 1800, 3,
                Set.of("post", "solution", "pm"), norm, 1440, true, false,
                py, sym, emoji, collapse);
    }

    @Test
    void disabledDoesNothing() {
        when(settings.load()).thenReturn(cfg(false, "block", false));
        assertThat(service.checkOrThrow(5L, "post", "包含测试词")).isEqualTo("包含测试词");
        verify(enforcer, never()).recordAndEnforce(any(), any(), any(), any(), any(), anyBoolean(), anyBoolean());
    }

    @Test
    void noHitReturnsOriginal() {
        when(settings.load()).thenReturn(cfg(true, "block", false));
        when(wordMapper.selectList(any())).thenReturn(List.of(word("违禁词", 2)));
        assertThat(service.checkOrThrow(5L, "post", "今天天气不错")).isEqualTo("今天天气不错");
        verify(enforcer, never()).recordAndEnforce(any(), any(), any(), any(), any(), anyBoolean(), anyBoolean());
    }

    @Test
    void level1HintRecordedButNotBlocked() {
        when(settings.load()).thenReturn(cfg(true, "block", false));
        when(wordMapper.selectList(any())).thenReturn(List.of(word("提示词", 1)));
        assertThat(service.checkOrThrow(5L, "post", "这里含提示词哦")).isEqualTo("这里含提示词哦");
        ArgumentCaptor<Boolean> blocked = ArgumentCaptor.forClass(Boolean.class);
        ArgumentCaptor<Boolean> hard = ArgumentCaptor.forClass(Boolean.class);
        verify(enforcer).recordAndEnforce(eq(5L), eq("post"), any(), any(), any(), blocked.capture(), hard.capture());
        assertThat(blocked.getValue()).isFalse();
        assertThat(hard.getValue()).isFalse();
    }

    @Test
    void level2BlockedWith400() {
        when(settings.load()).thenReturn(cfg(true, "block", false));
        when(wordMapper.selectList(any())).thenReturn(List.of(word("违禁词", 2)));
        assertThatThrownBy(() -> service.checkOrThrow(5L, "post", "x违禁词y"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("违禁词")
                .hasMessageContaining("已拦截");
        ArgumentCaptor<Boolean> blocked = ArgumentCaptor.forClass(Boolean.class);
        verify(enforcer).recordAndEnforce(eq(5L), eq("post"), any(), any(), any(), blocked.capture(), anyBoolean());
        assertThat(blocked.getValue()).isTrue();
    }

    @Test
    void level2NormalizationBypassDefeated() {
        when(settings.load()).thenReturn(cfg(true, "block", false));
        when(wordMapper.selectList(any())).thenReturn(List.of(word("违禁词", 2)));
        assertThatThrownBy(() -> service.checkOrThrow(5L, "post", "违 禁，词"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void level3HardBlocked() {
        when(settings.load()).thenReturn(cfg(true, "block", false));
        when(wordMapper.selectList(any())).thenReturn(List.of(word("硬拦词", 3)));
        assertThatThrownBy(() -> service.checkOrThrow(5L, "post", "硬拦词在此"))
                .isInstanceOf(IllegalArgumentException.class);
        ArgumentCaptor<Boolean> hard = ArgumentCaptor.forClass(Boolean.class);
        verify(enforcer).recordAndEnforce(eq(5L), eq("post"), any(), any(), any(), anyBoolean(), hard.capture());
        assertThat(hard.getValue()).isTrue();
    }

    @Test
    void replaceModeReplacesLevel2AndPasses() {
        when(settings.load()).thenReturn(cfg(true, "replace", false));
        when(wordMapper.selectList(any())).thenReturn(List.of(word("测试词", 2)));
        assertThat(service.checkOrThrow(5L, "post", "这是测试词内容")).isEqualTo("这是***内容");
        ArgumentCaptor<Boolean> blocked = ArgumentCaptor.forClass(Boolean.class);
        verify(enforcer).recordAndEnforce(eq(5L), eq("post"), any(), any(), any(), blocked.capture(), anyBoolean());
        assertThat(blocked.getValue()).isFalse();
    }

    @Test
    void replaceModeStillHardBlocksLevel3() {
        when(settings.load()).thenReturn(cfg(true, "replace", false));
        when(wordMapper.selectList(any())).thenReturn(List.of(word("硬拦词", 3)));
        assertThatThrownBy(() -> service.checkOrThrow(5L, "post", "硬拦词在此"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void exemptStaffSkipsFiltering() {
        when(settings.load()).thenReturn(cfg(true, "block", true));
        when(permissionResolver.isOwner(9L)).thenReturn(true);
        assertThat(service.checkOrThrow(9L, "post", "违禁词")).isEqualTo("违禁词");
        verify(enforcer, never()).recordAndEnforce(any(), any(), any(), any(), any(), anyBoolean(), anyBoolean());
    }

    @Test
    void systemUserIsAlwaysExempt() {
        when(settings.load()).thenReturn(cfg(true, "block", false));
        assertThat(service.checkOrThrow(1L, "post", "违禁词")).isEqualTo("违禁词");
        verify(enforcer, never()).recordAndEnforce(any(), any(), any(), any(), any(), anyBoolean(), anyBoolean());
    }

    @Test
    void allowWordExemptsWholeContent() {
        when(settings.load()).thenReturn(cfg(true, "block", false));
        when(wordMapper.selectList(any())).thenReturn(List.of(word("违禁词", 2)));
        when(allowMapper.selectList(any())).thenReturn(List.of(allow("术语")));
        assertThat(service.checkOrThrow(5L, "post", "这是术语与违禁词")).isEqualTo("这是术语与违禁词");
        verify(enforcer, never()).recordAndEnforce(any(), any(), any(), any(), any(), anyBoolean(), anyBoolean());
    }

    @Test
    void markdownImagePercentEncodedFilenameBlocked() {
        when(settings.load()).thenReturn(cfg(true, "block", false));
        when(wordMapper.selectList(any())).thenReturn(List.of(word("违禁词", 2)));
        String content = "看图 ![x](http://a/img/%E8%BF%9D%E7%A6%81%E8%AF%8D.png)";
        assertThatThrownBy(() -> service.checkOrThrow(5L, "post", content))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void statsMapsRows() {
        setAdminAuth();
        when(hitMapper.selectCount(any())).thenReturn(7L);
        when(hitMapper.topWords(any(), anyInt())).thenReturn(List.of(Map.of("word", "违禁词", "cnt", 4L)));
        when(hitMapper.topUsers(any(), anyInt())).thenReturn(List.of(Map.of("user_id", 5L, "username", "stu", "cnt", 3L)));
        when(hitMapper.dailyTrend(any())).thenReturn(List.of(Map.of("day", "2026-10-02", "cnt", 7L)));
        when(hitMapper.levelDistribution(any())).thenReturn(List.of(Map.of("level", 2, "cnt", 7L)));

        var vo = service.stats(7);
        assertThat(vo.getTotalHits()).isEqualTo(7L);
        assertThat(vo.getTopWords()).hasSize(1);
        assertThat(vo.getTopWords().get(0).getWord()).isEqualTo("违禁词");
        assertThat(vo.getTopUsers().get(0).getUsername()).isEqualTo("stu");
        assertThat(vo.getDaily()).hasSize(1);
        assertThat(vo.getLevels()).hasSize(1);
    }

    @Test
    void nullAndBlankTextSafe() {
        when(settings.load()).thenReturn(cfg(true, "block", false));
        assertThat(service.checkOrThrow(1L, "post", null)).isNull();
        assertThat(service.checkOrThrow(1L, "post", "")).isEqualTo("");
        verify(enforcer, never()).recordAndEnforce(any(), any(), any(), any(), any(), anyBoolean(), anyBoolean());
    }

    // ================= 变体识别（下一轮） =================

    @Test
    void pinyinVariantBlocked() {
        when(settings.load()).thenReturn(cfgV(true, true, true, true, true));
        when(wordMapper.selectList(any())).thenReturn(List.of(word("草泥马", 2)));
        assertThatThrownBy(() -> service.checkOrThrow(5L, "post", "caonima"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("草泥马");
        assertThatThrownBy(() -> service.checkOrThrow(5L, "post", "cao ni ma"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void pinyinMatchesWholeWordsAndCompleteSyllablesOnly() {
        when(settings.load()).thenReturn(cfgV(true, true, true, true, true));
        when(wordMapper.selectList(any())).thenReturn(List.of(word("西安", 2), word("台独", 2), word("草泥马", 2)));
        for (String allowed : List.of("题号种类太多了", "先做下一题", "xiande", "xicaonimaz", "ét a i d u", "taiduan")) {
            assertThat(service.checkOrThrow(5L, "post", allowed)).isEqualTo(allowed);
        }
        verify(enforcer, never()).recordAndEnforce(any(), any(), any(), any(), any(), anyBoolean(), anyBoolean());
        assertThatThrownBy(() -> service.checkOrThrow(5L, "post", "请勿发操你妈这样的内容"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("草泥马");
        assertThatThrownBy(() -> service.checkOrThrow(5L, "post", "请勿发caonima这样的内容"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("草泥马");
    }

    @Test
    void symbolVariantBlocked() {
        when(settings.load()).thenReturn(cfgV(true, true, true, true, true));
        when(wordMapper.selectList(any())).thenReturn(List.of(word("草泥马", 2)));
        assertThatThrownBy(() -> service.checkOrThrow(5L, "post", "草.泥.马"))
                .isInstanceOf(IllegalArgumentException.class);
        // 非基准标点集的符号（⊙）需 stripSymbols 才剔除
        assertThatThrownBy(() -> service.checkOrThrow(5L, "post", "草⊙泥⊙马"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void emojiVariantBlocked() {
        when(settings.load()).thenReturn(cfgV(true, true, true, true, true));
        when(wordMapper.selectList(any())).thenReturn(List.of(word("草泥马", 2)));
        assertThatThrownBy(() -> service.checkOrThrow(5L, "post", "草🐴泥马"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void collapseVariantBlocked() {
        when(settings.load()).thenReturn(cfgV(true, true, true, true, true));
        when(wordMapper.selectList(any())).thenReturn(List.of(word("草泥马", 2)));
        assertThatThrownBy(() -> service.checkOrThrow(5L, "post", "草草泥泥马马"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void variantSwitchesOffDoNotHit() {
        when(wordMapper.selectList(any())).thenReturn(List.of(word("草泥马", 2)));
        // 拼音关闭
        when(settings.load()).thenReturn(cfgV(true, false, true, true, true));
        assertThat(service.checkOrThrow(5L, "post", "caonima")).isEqualTo("caonima");
        // 符号关闭（⊙ 非基准标点集，保留 → 不命中）
        when(settings.load()).thenReturn(cfgV(true, true, false, true, true));
        assertThat(service.checkOrThrow(5L, "post", "草⊙泥⊙马")).isEqualTo("草⊙泥⊙马");
        // emoji 关闭 + 符号关闭（emoji 保留 → 不命中）
        when(settings.load()).thenReturn(cfgV(true, true, false, false, true));
        assertThat(service.checkOrThrow(5L, "post", "草🐴泥马")).isEqualTo("草🐴泥马");
        // 重复压缩关闭
        when(settings.load()).thenReturn(cfgV(true, true, true, true, false));
        assertThat(service.checkOrThrow(5L, "post", "草草泥泥马马")).isEqualTo("草草泥泥马马");
    }

    @Test
    void variantDoesNotFalsePositiveNormalWords() {
        when(settings.load()).thenReturn(cfgV(true, true, true, true, true));
        when(wordMapper.selectList(any())).thenReturn(List.of(word("草泥马", 2)));
        // 含「马尾/马路」不应被「草泥马」或其拼音误伤
        assertThat(service.checkOrThrow(5L, "post", "马尾很好看，骑马去马路"))
                .isEqualTo("马尾很好看，骑马去马路");
        assertThat(service.checkOrThrow(5L, "post", "Hello I ride a horse"))
                .isEqualTo("Hello I ride a horse");
    }

    @Test
    void allowWordExemptsPinyinVariant() {
        when(settings.load()).thenReturn(cfgV(true, true, true, true, true));
        when(wordMapper.selectList(any())).thenReturn(List.of(word("草泥马", 2)));
        when(allowMapper.selectList(any())).thenReturn(List.of(allow("术语")));
        assertThat(service.checkOrThrow(5L, "post", "caonima在讲术语"))
                .isEqualTo("caonima在讲术语");
    }

    @Test
    void replaceModePinyinVariantStillBlocks() {
        when(settings.load()).thenReturn(new SensitiveSettings.Cfg(true, "replace", 1800, 3,
                Set.of("post"), true, 1440, true, false, true, true, true, true));
        when(wordMapper.selectList(any())).thenReturn(List.of(word("草泥马", 2)));
        // 拼音形态无法回写替换 → 按拦截处理
        assertThatThrownBy(() -> service.checkOrThrow(5L, "post", "caonima"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
