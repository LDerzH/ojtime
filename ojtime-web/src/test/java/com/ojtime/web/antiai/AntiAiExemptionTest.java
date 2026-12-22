package com.ojtime.web.antiai;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.ojtime.web.antiai.entity.AntiAiViolation;
import com.ojtime.web.antiai.mapper.AntiAiViolationMapper;
import com.ojtime.web.antiai.service.AntiAiService;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.forcenotice.ForceNoticeService;
import com.ojtime.web.record.entity.Record;
import com.ojtime.web.record.entity.User;
import com.ojtime.web.record.mapper.RecordMapper;
import com.ojtime.web.record.mapper.UserMapper;
import com.ojtime.web.role.RolePermissionResolver;
import com.ojtime.web.setting.SystemSettingService;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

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
            records, null, null, null, null, roles, null, notices);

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
