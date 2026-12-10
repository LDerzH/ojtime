package com.ojtime.web.journey;

import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.PermKeys;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class JourneyAccessTest {
    private final JdbcTemplate db = mock(JdbcTemplate.class);
    private final JourneyController api = new JourneyController(db,null,null,null,null,null);
    private void login(long uid, Set<String> permissions) {
        var user = new CurrentUser(uid,"user",0,0,permissions);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(user,null,List.of()));
    }
    @AfterEach void clear() { SecurityContextHolder.clearContext(); }

    @Test void anotherStudentsAssignmentIsInaccessible() {
        login(7, Set.of());
        when(db.queryForList(anyString(),eq(18L),eq(7L),eq(7L))).thenReturn(List.of());
        assertThrows(AccessDeniedException.class,()->api.detail(18));
        verify(db).queryForList(anyString(),eq(18L),eq(7L),eq(7L));
        verifyNoMoreInteractions(db);
    }

    @Test void teacherCannotHandInForStudent() {
        login(5, Set.of(PermKeys.CONTEST_CREATE));
        when(db.queryForList(anyString(),eq(18L),eq(5L),eq(5L))).thenReturn(List.of(Map.of("student_id",7L)));
        assertThrows(IllegalArgumentException.class,()->api.finish(18));
        verify(db).queryForList(anyString(),eq(18L),eq(5L),eq(5L));
        verifyNoMoreInteractions(db);
    }

    @Test void studentCannotRequestAnAiSheet() {
        login(7, Set.of());
        assertThrows(AccessDeniedException.class,()->api.sheet(Map.of("scope","数组")));
        verifyNoInteractions(db);
    }
}
