package com.ojtime.web.antiai;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.ojtime.web.antiai.entity.AntiAiViolation;
import com.ojtime.web.antiai.mapper.AntiAiViolationMapper;
import com.ojtime.web.antiai.service.AntiAiService;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.forcenotice.ForceNoticeService;
import com.ojtime.web.record.entity.User;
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
    private final UserMapper users = mock(UserMapper.class);
    private final SystemSettingService settings = mock(SystemSettingService.class);
    private final RolePermissionResolver roles = mock(RolePermissionResolver.class);
    private final ForceNoticeService notices = mock(ForceNoticeService.class);
    private final AntiAiService service = new AntiAiService(violations, settings, null, users,
            null, null, null, null, null, roles, null, notices);

    @Test
    void matchedTeacherAndAdministratorSubmissionsHaveNoSideEffects() {
        when(settings.getRaw("antiai.defaultVar")).thenReturn("test_var");
        when(roles.effectivePermissions(3L, null)).thenReturn(Set.of(PermKeys.IDENTITY_TEACHER));
        when(roles.effectivePermissions(4L, null)).thenReturn(Set.of(PermKeys.IDENTITY_ADMIN));

        assertFalse(service.detectAndPunish(null, 6L, 3L, null, "int test_var;"));
        assertFalse(service.detectAndPunish(null, 7L, 4L, 8L, "int test_var;"));
        verifyNoInteractions(violations, users, notices);
    }

    @Test
    void ordinaryStudentHitStillCreatesViolationAndNotice() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), "test"), User.class);
        when(settings.getRaw("antiai.defaultVar")).thenReturn("test_var");
        when(roles.effectivePermissions(9L, null)).thenReturn(Set.of(PermKeys.PROBLEM_SUBMIT));

        assertTrue(service.detectAndPunish(null, 6L, 9L, null, "int test_var;"));
        verify(violations).insert(any(AntiAiViolation.class));
        verify(notices).createAsSystem(any(), isNull());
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
