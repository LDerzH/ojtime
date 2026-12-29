package com.ojtime.web.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ojtime.web.ai.dto.AiChatRequest;
import com.ojtime.web.ai.dto.AiProvider;
import com.ojtime.web.ai.mapper.AiConversationMapper;
import com.ojtime.web.ai.mapper.AiCreditBalanceMapper;
import com.ojtime.web.ai.mapper.AiMessageMapper;
import com.ojtime.web.ai.teacher.TeacherAiConfigService;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.clazz.ClazzFeatureService;
import com.ojtime.web.clazz.entity.Clazz;
import com.ojtime.web.common.ServiceUnavailableException;
import com.ojtime.web.problem.mapper.ProblemMapper;
import com.ojtime.web.setting.SystemSettingService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AiClassAnswerTest {
    private final CurrentUser student = new CurrentUser(7L, "student", 0, 0, Set.of(PermKeys.AI_USE));
    private final SystemSettingService settings = mock(SystemSettingService.class);
    private final ClazzFeatureService features = mock(ClazzFeatureService.class);
    private final TeacherAiConfigService teachers = mock(TeacherAiConfigService.class);
    private final AiCreditBalanceMapper credit = mock(AiCreditBalanceMapper.class);
    private final AiService ai = new AiService(mock(AiMessageMapper.class), mock(AiConversationMapper.class),
            mock(ProblemMapper.class), settings, new ObjectMapper(), mock(AiCreditExchangeService.class),
            credit, mock(AiContestGuard.class), features, teachers);

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void usesTheSelectedTeacherEvenWhenSomeoneElseOwnsTheClass() {
        when(settings.isAiEnabled()).thenReturn(true);
        login(student);
        Clazz clazz = new Clazz();
        clazz.setId(17L);
        clazz.setName("Algorithms");
        clazz.setOwnerId(99L);
        clazz.setAiTeacherId(28L);
        when(features.answerClass(student.id())).thenReturn(clazz);
        AiProvider provider = new AiProvider();
        provider.setName("Class model");
        when(teachers.resolveOwnProviders(28L)).thenReturn(List.of(provider));

        assertTrue(ai.status().isConfigured());
        assertEquals("Algorithms", ai.status().getClazzName());
        assertEquals(List.of(provider), ai.requireProviders(student));
        verify(teachers, never()).resolveOwnProviders(99L);
        verify(settings, never()).getAiProviders();
    }

    @Test
    void blocksBothChatEndpointsBeforeSpendingCreditWhenClassIsClosedOrTeacherUnavailable() {
        when(settings.isAiEnabled()).thenReturn(true);
        login(student);
        var request = new AiChatRequest();

        assertFalse(ai.status().isEnabled());
        assertThrows(AccessDeniedException.class, () -> ai.chat(request));
        assertThrows(AccessDeniedException.class,
                () -> ai.chatStream(request, student, (kind, data) -> {}, () -> {}));

        Clazz clazz = new Clazz();
        clazz.setName("Algorithms");
        clazz.setAiTeacherId(28L);
        when(features.answerClass(student.id())).thenReturn(clazz);
        when(teachers.resolveOwnProviders(28L)).thenReturn(List.of());
        assertTrue(ai.status().isEnabled());
        assertFalse(ai.status().isConfigured());
        assertThrows(ServiceUnavailableException.class, () -> ai.chat(request));
        assertThrows(ServiceUnavailableException.class,
                () -> ai.chatStream(request, student, (kind, data) -> {}, () -> {}));
        verify(credit, never()).deductIfEnough(student.id(), 1);
        verify(settings, never()).getAiProviders();
    }

    private void login(CurrentUser user) {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(user, null, List.of()));
    }
}
