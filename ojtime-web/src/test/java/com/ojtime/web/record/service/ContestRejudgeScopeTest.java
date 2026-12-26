package com.ojtime.web.record.service;

import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.clazz.CampusScope;
import com.ojtime.web.contest.ContestService;
import com.ojtime.web.contest.entity.Contest;
import com.ojtime.web.problem.ProblemDataRevisionService;
import com.ojtime.web.problem.ProblemDataStorageService;
import com.ojtime.web.problem.mapper.ProblemMapper;
import com.ojtime.web.record.entity.User;
import com.ojtime.web.record.mapper.RecordCaseMapper;
import com.ojtime.web.record.mapper.RecordJudgeHistoryMapper;
import com.ojtime.web.record.mapper.RecordMapper;
import com.ojtime.web.record.mapper.RejudgeLogMapper;
import com.ojtime.web.record.mapper.UserMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ContestRejudgeScopeTest {

    private final UserMapper users = mock(UserMapper.class);
    private final ContestService contests = mock(ContestService.class);
    private final RecordMapper records = mock(RecordMapper.class);
    private final RejudgeLogMapper logs = mock(RejudgeLogMapper.class);
    private final RejudgeService service = new RejudgeService(records, mock(RecordCaseMapper.class),
            mock(ProblemMapper.class), logs, mock(RecordJudgeHistoryMapper.class), contests,
            mock(ProblemDataStorageService.class), mock(ProblemDataRevisionService.class), new CampusScope(users));

    @AfterEach
    void clearAuthentication() {
        SecurityContextHolder.clearContext();
    }

    @ParameterizedTest
    @ValueSource(strings = {"contest", "homework"})
    void canRejudgeAnotherTeacherEventInOwnCampus(String kind) {
        signIn(3L, PermKeys.CONTEST_REJUDGE_CAMPUS);
        event(3L, 12L, kind);
        when(records.selectList(any())).thenReturn(List.of());

        assertEquals(51L, service.rejudgeContest(51L).getTargetId());
        verify(records).selectList(any());
        verify(logs).insert(any(com.ojtime.web.record.entity.RejudgeLog.class));
    }

    @Test
    void campusGrantRejectsOtherCampusEvenForOwnerOrSchoolEditor() {
        signIn(3L, PermKeys.CONTEST_REJUDGE_CAMPUS, PermKeys.CONTEST_EDIT_SCHOOL);
        event(1L, 11L, "contest");

        assertThrows(AccessDeniedException.class, () -> service.rejudgeContest(51L));
        verifyNoInteractions(records, logs);
    }

    @Test
    void campusGrantRejectsEventWithoutCampus() {
        signIn(3L, PermKeys.CONTEST_REJUDGE_CAMPUS);
        event(null, 11L, "homework");

        assertThrows(AccessDeniedException.class, () -> service.rejudgeContest(51L));
        verifyNoInteractions(records, logs);
    }

    @Test
    void campusGrantRejectsActorWithoutCampus() {
        signIn(null, PermKeys.CONTEST_REJUDGE_CAMPUS);
        event(3L, 12L, "contest");

        assertThrows(AccessDeniedException.class, () -> service.rejudgeContest(51L));
        verifyNoInteractions(records, logs);
    }

    @Test
    void campusGrantDoesNotAuthorizeByProblem() {
        signIn(3L, PermKeys.CONTEST_REJUDGE_CAMPUS);

        assertThrows(AccessDeniedException.class, () -> service.previewProblem(7L, null));
        assertThrows(AccessDeniedException.class, () -> service.rejudgeProblem(7L, null));
        verifyNoInteractions(records, logs);
    }

    @Test
    void ownerWithoutCampusGrantKeepsExistingAccess() {
        signIn(3L);
        event(1L, 11L, "contest");
        when(records.selectList(any())).thenReturn(List.of());

        assertEquals(51L, service.rejudgeContest(51L).getTargetId());
    }

    private void signIn(Long campusId, String... perms) {
        User user = new User();
        user.setCampusId(campusId);
        when(users.selectById(11L)).thenReturn(user);
        CurrentUser actor = new CurrentUser(11L, "teacher", 0, 0, Set.of(perms));
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(actor, null, List.of()));
    }

    private void event(Long campusId, Long ownerId, String kind) {
        Contest contest = new Contest();
        contest.setId(51L);
        contest.setOwnerId(ownerId);
        contest.setCampusId(campusId);
        contest.setKind(kind);
        when(contests.requireVisible(51L)).thenReturn(contest);
    }
}
