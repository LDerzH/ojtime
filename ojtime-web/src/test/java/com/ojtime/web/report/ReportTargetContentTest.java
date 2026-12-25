package com.ojtime.web.report;

import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.message.entity.Message;
import com.ojtime.web.message.mapper.MessageMapper;
import com.ojtime.web.report.entity.Report;
import com.ojtime.web.report.mapper.ReportMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ReportTargetContentTest {
    @AfterEach
    void clearUser() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void checksReportPermissionBeforeReadingTheTarget() {
        var mapper = mock(ReportMapper.class);
        var service = new ReportService(mapper, null, null, null, null, null, null);
        authenticate(Set.of(PermKeys.MESSAGE_SEND));

        assertThrows(AccessDeniedException.class, () -> service.targetContent(7L));
        verifyNoInteractions(mapper);
    }

    @Test
    void returnsExactReportedTextAndAttachmentName() {
        var reports = mock(ReportMapper.class);
        var messages = mock(MessageMapper.class);
        var service = new ReportService(reports, null, null, null, messages, null, null);
        authenticate(Set.of(PermKeys.CONTENT_MODERATE));
        var report = new Report();
        report.setTargetType("pm");
        report.setTargetId(81L);
        when(reports.selectById(7L)).thenReturn(report);
        var message = new Message();
        message.setContent("line 1\n  line 2");
        message.setFileName("example.txt");
        when(messages.selectById(81L)).thenReturn(message);

        assertEquals(new ReportService.TargetContent("line 1\n  line 2", "example.txt"), service.targetContent(7L));
    }

    private void authenticate(Set<String> permissions) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                new CurrentUser(99L, "fixture", 0, 0, permissions), null, List.of()));
    }
}
