package com.ojtime.web.role;

import com.ojtime.web.admin.dto.BatchRolesRequest;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.clazz.TeachingScope;
import com.ojtime.web.record.entity.User;
import com.ojtime.web.record.mapper.UserMapper;
import com.ojtime.web.role.dto.RoleAssignRequest;
import com.ojtime.web.role.entity.Role;
import com.ojtime.web.role.mapper.RoleMapper;
import com.ojtime.web.role.mapper.UserRoleMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class UserRoleAssignmentTest {
    private final RoleMapper roles = mock(RoleMapper.class);
    private final UserRoleMapper links = mock(UserRoleMapper.class);
    private final UserMapper users = mock(UserMapper.class);
    private final RolePermissionResolver permissions = mock(RolePermissionResolver.class);
    private final TeachingScope scope = mock(TeachingScope.class);
    private final UserRoleService service = new UserRoleService(roles, links, users, permissions, scope);

    @AfterEach
    void clearSession() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void rosterManagementAloneCannotAssignRolesInBulk() {
        login(Set.of(PermKeys.USER_MANAGE));
        assertThrows(AccessDeniedException.class, () -> service.batchSetRoles(batchRequest()));
        verifyNoInteractions(roles, links);
    }

    @Test
    void teacherWithRosterPermissionsStillCannotAssignAnElevatedRole() {
        login(Set.of(PermKeys.IDENTITY_TEACHER, PermKeys.USER_MANAGE, PermKeys.USER_ROLE_ASSIGN));
        var role = new Role();
        role.setName("管理员");
        when(roles.selectBatchIds(any())).thenReturn(List.of(role));

        assertThrows(AccessDeniedException.class, () -> service.batchSetRoles(batchRequest()));
        verifyNoInteractions(links);
    }

    @Test
    void teacherCannotChangeStudentOutsideTheirTeachingScope() {
        login(Set.of(PermKeys.IDENTITY_TEACHER, PermKeys.USER_MANAGE, PermKeys.USER_ROLE_ASSIGN));
        var student = new User();
        student.setId(22L);
        when(users.selectOne(any())).thenReturn(student);
        when(permissions.effectivePermissions(22L, student.getPermission())).thenReturn(Set.of());

        var request = new RoleAssignRequest();
        request.setRoleIds(List.of(1L));
        assertThrows(AccessDeniedException.class, () -> service.setUserRoles(22L, request));
        verifyNoInteractions(links);
    }

    private static BatchRolesRequest batchRequest() {
        var request = new BatchRolesRequest();
        request.setUserIds(List.of(22L));
        request.setRoleIds(List.of(3L));
        request.setMode("append");
        return request;
    }

    private static void login(Set<String> permissions) {
        var user = new CurrentUser(20L, "fixture", 0, 0, permissions);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(user, null, List.of()));
    }
}
