package com.ojtime.web.clazz;

import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.record.entity.User;
import com.ojtime.web.record.mapper.UserMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * {@link CampusScope} 单测（多校区改造 R2）：校区范围内判定是本轮安全底线，
 * 覆盖「校区级强制本校区 / 校级可跨校区 / owner·系统号恒跨」三条。
 */
class CampusScopeTest {

    private static final String SCHOOL_KEY = PermKeys.PROBLEM_VIEW_SCHOOL;
    private static final long UID = 7L;
    private static final long OWN_CAMPUS = 1L;
    private static final long OTHER_CAMPUS = 2L;

    private UserMapper userMapper;
    private CampusScope scope;

    @BeforeEach
    void setUp() {
        userMapper = mock(UserMapper.class);
        scope = new CampusScope(userMapper);
        User u = new User();
        u.setId(UID);
        u.setCampusId(OWN_CAMPUS);
        when(userMapper.selectById(UID)).thenReturn(u);
    }

    private static CurrentUser cu(String username, Set<String> perms) {
        return new CurrentUser(UID, username, 0, 0, perms);
    }

    @Test
    void 本人校区_读取正确() {
        assertEquals(OWN_CAMPUS, scope.campusIdOf(cu("teacher_a", Set.of(PermKeys.RECORD_VIEW_STAFF))));
        assertNull(scope.campusIdOf((CurrentUser) null));
    }

    @Test
    void 教师无校级点_不可跨校区() {
        CurrentUser t = cu("teacher_a", Set.of(PermKeys.RECORD_VIEW_STAFF));
        assertFalse(scope.canCross(t, SCHOOL_KEY));
    }

    @Test
    void 持校级点_可跨校区() {
        CurrentUser t = cu("teacher_a", Set.of(SCHOOL_KEY));
        assertTrue(scope.canCross(t, SCHOOL_KEY));
    }

    @Test
    void owner与系统号_恒可跨校区_无需校级点() {
        assertTrue(scope.canCross(cu("LDerzH", Set.of()), SCHOOL_KEY));
        assertTrue(scope.canCross(cu("admin", Set.of()), SCHOOL_KEY));
    }

    @Test
    void 校区级查询_不传校区_强制本人校区() {
        CurrentUser t = cu("teacher_a", Set.of(PermKeys.RECORD_VIEW_STAFF));
        assertEquals(OWN_CAMPUS, scope.resolve(t, null, SCHOOL_KEY));
        assertEquals(OWN_CAMPUS, scope.resolve(t, OWN_CAMPUS, SCHOOL_KEY));
    }

    @Test
    void 校区级查询_传别校区_403() {
        CurrentUser t = cu("teacher_a", Set.of(PermKeys.RECORD_VIEW_STAFF));
        assertThrows(AccessDeniedException.class, () -> scope.resolve(t, OTHER_CAMPUS, SCHOOL_KEY));
    }

    @Test
    void 校级查询_可传任意校区或全校() {
        CurrentUser t = cu("teacher_a", Set.of(SCHOOL_KEY));
        assertEquals(OTHER_CAMPUS, scope.resolve(t, OTHER_CAMPUS, SCHOOL_KEY));
        assertNull(scope.resolve(t, null, SCHOOL_KEY));
    }

    @Test
    void 未设置校区_查询403() {
        User noCampus = new User();
        noCampus.setId(99L);
        when(userMapper.selectById(99L)).thenReturn(noCampus);
        CurrentUser t = new CurrentUser(99L, "teacher_x", 0, 0, Set.of(PermKeys.RECORD_VIEW_STAFF));
        assertThrows(AccessDeniedException.class, () -> scope.resolve(t, null, SCHOOL_KEY));
    }

    @Test
    void 写入_校区级只能写本校区() {
        CurrentUser t = cu("teacher_a", Set.of(PermKeys.GRADE_MANAGE));
        assertEquals(OWN_CAMPUS, scope.resolveForWrite(t, null, SCHOOL_KEY));
        assertEquals(OWN_CAMPUS, scope.resolveForWrite(t, OWN_CAMPUS, SCHOOL_KEY));
        assertThrows(AccessDeniedException.class, () -> scope.resolveForWrite(t, OTHER_CAMPUS, SCHOOL_KEY));
    }

    @Test
    void 写入_校级必须显式指定校区() {
        CurrentUser t = cu("teacher_a", Set.of(SCHOOL_KEY));
        assertEquals(OTHER_CAMPUS, scope.resolveForWrite(t, OTHER_CAMPUS, SCHOOL_KEY));
        assertThrows(IllegalArgumentException.class, () -> scope.resolveForWrite(t, null, SCHOOL_KEY));
    }
}
