package com.ojtime.web.antiai;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.ojtime.web.antiai.entity.AntiAiViolation;
import com.ojtime.web.antiai.mapper.AntiAiViolationMapper;
import com.ojtime.web.antiai.service.AntiAiBroadcastService;
import com.ojtime.web.antiai.service.AntiAiService;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.forcenotice.ForceNoticeService;
import com.ojtime.web.forcenotice.dto.ForceNoticeCreateRequest;
import com.ojtime.web.record.entity.Record;
import com.ojtime.web.record.entity.User;
import com.ojtime.web.record.mapper.RecordMapper;
import com.ojtime.web.record.mapper.UserMapper;
import com.ojtime.web.role.RolePermissionResolver;
import com.ojtime.web.setting.SystemSettingService;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AntiAiExemptionTest {
    private final AntiAiViolationMapper violations = mock(AntiAiViolationMapper.class);
    private final RecordMapper records = mock(RecordMapper.class);
    private final UserMapper users = mock(UserMapper.class);
    private final SystemSettingService settings = mock(SystemSettingService.class);
    private final RolePermissionResolver roles = mock(RolePermissionResolver.class);
    private final ForceNoticeService notices = mock(ForceNoticeService.class);
    private final AntiAiService service = new AntiAiService(violations, settings, null, users,
            records, null, null, null, null, roles, null, notices, null, null);

    @Test
    void matchedTeacherAndAdministratorSubmissionsHaveNoSideEffects() {
        when(settings.getRaw("antiai.defaultVar")).thenReturn("test_var");
        when(roles.effectivePermissions(3L, null)).thenReturn(Set.of(PermKeys.IDENTITY_TEACHER));
        when(roles.effectivePermissions(4L, null)).thenReturn(Set.of(PermKeys.IDENTITY_ADMIN));

        assertFalse(service.detectAndPunish(null, 6L, 3L, null, "int test_var;"));
        assertFalse(service.detectAndPunish(null, 7L, 4L, 8L, "int test_var;"));
        verifyNoInteractions(violations, users, notices, records);
    }

    @Test
    void ordinaryStudentHitCancelsTheSubmissionBeforeNotifying() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), "test"), User.class);
        when(settings.getRaw("antiai.defaultVar")).thenReturn("test_var");
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), "test"), Record.class);
        when(roles.effectivePermissions(9L, null)).thenReturn(Set.of(PermKeys.PROBLEM_SUBMIT));
        Record queued = new Record();
        queued.setId(6L);
        queued.setStatus("WAITING");
        queued.setScore(0);
        when(records.selectOne(any())).thenReturn(queued);

        assertTrue(service.detectAndPunish(null, 6L, 9L, null, "int test_var;"));
        var ordered = inOrder(records, violations, notices);
        ordered.verify(records).update(isNull(), any());
        ordered.verify(violations).insert(argThat((AntiAiViolation row) ->
                row.getRecordId().equals(6L) && row.getActionTaken().contains("取消本次提交")));
        ordered.verify(notices).createAsSystem(any(), isNull());
    }

    @Test
    void rapidHitsOnSameProblemAreCoalescedIntoOneCount() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), "test"), User.class);
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), "test"), Record.class);
        when(settings.getRaw("antiai.defaultVar")).thenReturn("test_var");
        when(settings.getRaw("antiai.escalation.enabled")).thenReturn("true");
        when(roles.effectivePermissions(9L, null)).thenReturn(Set.of(PermKeys.PROBLEM_SUBMIT));
        Record queued = new Record();
        queued.setId(6L);
        queued.setStatus("WAITING");
        queued.setScore(0);
        when(records.selectOne(any())).thenReturn(queued);

        // 同一题 30 分钟内 4 连击 → 合并为 1 次 → 仍 L1
        OffsetDateTime base = OffsetDateTime.now().minusMinutes(50);
        when(violations.selectList(any())).thenReturn(List.of(
                violation(9L, 500L, base),
                violation(9L, 500L, base.plusMinutes(1)),
                violation(9L, 500L, base.plusMinutes(2)),
                violation(9L, 500L, base.plusMinutes(29))));

        assertTrue(service.detectAndPunish(null, 6L, 9L, null, "int test_var;"));
        verify(violations, never()).update(any(), any());
    }

    @Test
    void secondCountedHitEscalatesToLevelTwoWithLongerMark() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), "test"), User.class);
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), "test"), Record.class);
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), "test"), AntiAiViolation.class);
        when(settings.getRaw("antiai.defaultVar")).thenReturn("test_var");
        when(settings.getRaw("antiai.escalation.enabled")).thenReturn("true");
        when(roles.effectivePermissions(9L, null)).thenReturn(Set.of(PermKeys.PROBLEM_SUBMIT));
        Record queued = new Record();
        queued.setId(6L);
        queued.setStatus("WAITING");
        queued.setScore(0);
        when(records.selectOne(any())).thenReturn(queued);

        OffsetDateTime now = OffsetDateTime.now();
        when(violations.selectList(any())).thenReturn(List.of(
                violation(9L, 500L, now.minusHours(3)),
                violation(9L, 600L, now.minusMinutes(1))));

        assertTrue(service.detectAndPunish(null, 6L, 9L, null, "int test_var;"));
        verify(violations).update(any(), any());
        ArgumentCaptor<ForceNoticeCreateRequest> cap = ArgumentCaptor.forClass(ForceNoticeCreateRequest.class);
        verify(notices).createAsSystem(cap.capture(), isNull());
        assertTrue(cap.getValue().getContent().contains("L2"));
        assertTrue(cap.getValue().getContent().contains("14天"));
    }

    private static AntiAiViolation violation(Long userId, Long problemId, OffsetDateTime at) {
        AntiAiViolation v = new AntiAiViolation();
        v.setUserId(userId);
        v.setProblemId(problemId);
        v.setCreatedAt(at);
        v.setRevoked(false);
        return v;
    }

    @Test
    void levelThreeAsksTeacherInsteadOfAutoBroadcasting() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), "test"), User.class);
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), "test"), Record.class);
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), "test"), AntiAiViolation.class);
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForList(anyString(), eq(Long.class), any(Object[].class)))
                .thenAnswer(inv -> ((String) inv.getArgument(0)).contains("clazz_member") ? List.of(8L) : List.of(77L));
        AntiAiBroadcastService broadcasts = mock(AntiAiBroadcastService.class);
        AntiAiService svc = new AntiAiService(violations, settings, null, users,
                records, null, null, null, null, roles, null, notices, jdbc, broadcasts);

        when(settings.getRaw("antiai.defaultVar")).thenReturn("test_var");
        when(settings.getRaw("antiai.escalation.enabled")).thenReturn("true");
        when(roles.effectivePermissions(9L, null)).thenReturn(Set.of(PermKeys.PROBLEM_SUBMIT));
        Record queued = new Record();
        queued.setId(6L);
        queued.setStatus("WAITING");
        queued.setScore(0);
        when(records.selectOne(any())).thenReturn(queued);

        OffsetDateTime now = OffsetDateTime.now();
        when(violations.selectList(any())).thenReturn(List.of(
                violation(9L, 501L, now.minusHours(5)),
                violation(9L, 502L, now.minusHours(4)),
                violation(9L, 503L, now.minusMinutes(5))));

        assertTrue(svc.detectAndPunish(null, 6L, 9L, null, "int test_var;"));

        // L3：先问班主任，而不是自动发全班通报
        ArgumentCaptor<String> studentName = ArgumentCaptor.forClass(String.class);
        verify(broadcasts).requestApproval(any(), anyList(), studentName.capture());
        assertEquals("#9", studentName.getValue());
        // 只给学生发强制警告（没有自动 clazz 通报）
        ArgumentCaptor<ForceNoticeCreateRequest> cap = ArgumentCaptor.forClass(ForceNoticeCreateRequest.class);
        verify(notices).createAsSystem(cap.capture(), isNull());
        assertEquals("user", cap.getValue().getTargetType());
        assertTrue(cap.getValue().getContent().contains("L3"));
        assertTrue(cap.getValue().getContent().contains("30天"));
    }

    @Test
    void manualMarkChecksTheTargetRatherThanTheActingAdministrator() {
        when(users.selectById(3L)).thenReturn(new User());
        when(roles.effectivePermissions(3L, null)).thenReturn(Set.of(PermKeys.IDENTITY_TEACHER));
        var actor = new CurrentUser(4L, "admin", 0, 0, Set.of(PermKeys.ANTI_AI_MARK));
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(actor, null, List.of()));
        try {
            assertThrows(IllegalArgumentException.class, () -> service.markCheater(3L, 4L, "test"));
            verifyNoInteractions(violations, notices);
        } finally {
            SecurityContextHolder.clearContext();
        }
    }
}
