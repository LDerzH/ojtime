package com.ojtime.web.ai;

import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.PermKeys;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.ResultSetExtractor;
import org.springframework.security.access.AccessDeniedException;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AiContestGuardTest {
    @Test
    void matchesProblemReferencesWithoutMatchingPidPrefixes() {
        assertTrue(AiContestGuard.refersToProblem("怎么做 p105?", "怎么做p105?", "P105", "路径上的树", null));
        assertFalse(AiContestGuard.refersToProblem("p1050", "p1050", "P105", "路径上的树", null));
        assertTrue(AiContestGuard.refersToProblem("求 路径上的树 的思路", "求路径上的树的思路",
                "P105", "路径上的树", null));
        String excerpt = "abcdefghij".repeat(8);
        assertTrue(AiContestGuard.refersToProblem(excerpt, excerpt, "P105", "路径上的树", excerpt));
    }

    @Test
    void refusesForStudentsAndKeepsTeacherAccess() {
        var jdbc = mock(JdbcTemplate.class);
        var guard = new AiContestGuard(jdbc);
        var teacher = new CurrentUser(2L, "teacher", 0, 0, Set.of(PermKeys.IDENTITY_TEACHER));
        guard.check(teacher, 9L, null, List.of("p105"));
        verifyNoInteractions(jdbc);

        when(jdbc.query(anyString(), org.mockito.ArgumentMatchers.<ResultSetExtractor<Boolean>>any(), eq(99L)))
                .thenReturn(true);
        var student = new CurrentUser(99L, "student", 0, 0, Set.of());
        var denied = assertThrows(AccessDeniedException.class,
                () -> guard.check(student, null, 9L, List.of("继续讲")));
        assertTrue(denied.getMessage().contains("请诚信应考"));
    }
}
