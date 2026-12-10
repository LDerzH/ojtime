package com.ojtime.web.sensitive;

import com.ojtime.web.audit.AuditService;
import com.ojtime.web.message.mute.MuteService;
import com.ojtime.web.message.mute.dto.MuteRowVO;
import com.ojtime.web.sensitive.entity.SensitiveHitLog;
import com.ojtime.web.sensitive.mapper.SensitiveHitLogMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 渐进处罚单测：阈值（滑动窗口计数）、level3 首次即禁、未拦截不处罚、回填/审计、已禁不叠加。
 */
class SensitiveEnforcerTest {

    private SensitiveHitLogMapper hitMapper;
    private MuteService muteService;
    private AuditService auditService;
    private SensitiveEnforcer enforcer;

    @BeforeEach
    void setUp() {
        hitMapper = mock(SensitiveHitLogMapper.class);
        muteService = mock(MuteService.class);
        auditService = mock(AuditService.class);
        enforcer = new SensitiveEnforcer(hitMapper, muteService, auditService);
    }

    private static SensitiveSettings.Cfg cfg(int threshold) {
        return new SensitiveSettings.Cfg(true, "block", 1800, threshold,
                Set.of("post", "solution", "pm"), true, 1440, true, true,
                true, true, true, true);
    }

    private static List<SensitiveEnforcer.Hit> hits(int level) {
        return List.of(new SensitiveEnforcer.Hit("违禁词", level));
    }

    private static MuteRowVO muteRow(long id) {
        MuteRowVO r = new MuteRowVO();
        r.setId(id);
        return r;
    }

    @Test
    void belowThresholdBlocksButDoesNotMute() {
        when(hitMapper.selectCount(any())).thenReturn(2L);
        Long muteId = enforcer.recordAndEnforce(5L, "post", "x违禁词y", hits(2), cfg(3), true, false);
        assertThat(muteId).isNull();
        verify(hitMapper, times(1)).insert(any(SensitiveHitLog.class));
        verify(muteService, never()).applyBySystem(any(), any(), any(), any());
    }

    @Test
    void reachesThresholdMutesAndBackfills() {
        when(hitMapper.selectCount(any())).thenReturn(3L);
        when(muteService.applyBySystem(eq(5L), any(), any(), anyString())).thenReturn(muteRow(99L));
        Long muteId = enforcer.recordAndEnforce(5L, "post", "x违禁词y", hits(2), cfg(3), true, false);
        assertThat(muteId).isEqualTo(99L);
        verify(muteService, times(1)).applyBySystem(eq(5L), any(), any(), anyString());
        verify(hitMapper, times(1)).updateById(any(SensitiveHitLog.class));
        verify(auditService, times(1)).record(any());
    }

    @Test
    void level3MutesOnFirstHitIgnoringThreshold() {
        when(hitMapper.selectCount(any())).thenReturn(0L);
        when(muteService.applyBySystem(eq(7L), any(), any(), anyString())).thenReturn(muteRow(100L));
        Long muteId = enforcer.recordAndEnforce(7L, "post", "硬拦词", hits(3), cfg(3), true, true);
        assertThat(muteId).isEqualTo(100L);
        verify(muteService, times(1)).applyBySystem(eq(7L), any(), any(), anyString());
    }

    @Test
    void notBlockedNeverMutes() {
        when(hitMapper.selectCount(any())).thenReturn(99L);
        Long muteId = enforcer.recordAndEnforce(5L, "post", "提示词", hits(1), cfg(3), false, false);
        assertThat(muteId).isNull();
        verify(hitMapper, times(1)).insert(any(SensitiveHitLog.class));
        verify(muteService, never()).applyBySystem(any(), any(), any(), any());
    }

    @Test
    void alreadyMutedDoesNotDoublePunish() {
        when(hitMapper.selectCount(any())).thenReturn(10L);
        when(muteService.applyBySystem(eq(5L), any(), any(), anyString())).thenReturn(null);
        Long muteId = enforcer.recordAndEnforce(5L, "post", "x违禁词y", hits(2), cfg(3), true, false);
        assertThat(muteId).isNull();
        verify(muteService, times(1)).applyBySystem(eq(5L), any(), any(), anyString());
        verify(auditService, never()).record(any());
    }
}
