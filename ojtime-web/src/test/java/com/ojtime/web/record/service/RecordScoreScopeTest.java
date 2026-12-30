package com.ojtime.web.record.service;

import com.ojtime.web.antiai.service.AntiAiService;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.RealnameMasker;
import com.ojtime.web.clazz.CampusScope;
import com.ojtime.web.clazz.ClazzService;
import com.ojtime.web.clazz.TeachingScope;
import com.ojtime.web.config.StorageProperties;
import com.ojtime.web.contest.ContestService;
import com.ojtime.web.objective.service.ObjectiveDraftService;
import com.ojtime.web.problem.ProblemDataStorageService;
import com.ojtime.web.problem.mapper.ProblemMapper;
import com.ojtime.web.record.dto.RecordDetailVO;
import com.ojtime.web.record.entity.Record;
import com.ojtime.web.record.entity.User;
import com.ojtime.web.record.mapper.RecordCaseMapper;
import com.ojtime.web.record.mapper.RecordMapper;
import com.ojtime.web.record.mapper.UserMapper;
import com.ojtime.web.setting.SystemSettingService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RecordScoreScopeTest {

    private final RecordMapper records = mock(RecordMapper.class);
    private final RecordCaseMapper cases = mock(RecordCaseMapper.class);
    private final UserMapper users = mock(UserMapper.class);
    private final AntiAiService antiAi = mock(AntiAiService.class);
    private final RecordService service = new RecordService(
            records,
            cases,
            mock(ProblemMapper.class),
            mock(ProblemDataStorageService.class),
            users,
            mock(RealnameMasker.class),
            mock(StorageProperties.class),
            mock(ContestService.class),
            mock(SystemSettingService.class),
            mock(RejudgeService.class),
            mock(ObjectiveDraftService.class),
            antiAi,
            mock(TeachingScope.class),
            mock(ClazzService.class),
            mock(JdbcTemplate.class),
            new CampusScope(users)
    );

    @AfterEach
    void clearAuthentication() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void campusGrantAllowsCancelingAndRestoringOwnCampusNonContestRecord() {
        signIn(11L, 1L, PermKeys.RECORD_SCORE_MANAGE_CAMPUS, PermKeys.RECORD_VIEW_STAFF);
        Record rec = submission(27104L, 33L, 1L, null);
        when(records.selectOne(any())).thenReturn(rec);
        when(records.selectById(27104L)).thenReturn(rec);
        when(cases.selectList(any())).thenReturn(List.of());
        when(antiAi.hasActiveCancellation(27104L)).thenReturn(false);

        RecordDetailVO canceled = service.cancelScore(27104L, true);
        assertTrue(canceled.getCanceled());
        assertEquals("CANCELED", canceled.getStatus());
        assertTrue(canceled.isCanManageScore());
        verify(records).updateById(rec);

        RecordDetailVO restored = service.cancelScore(27104L, false);
        assertFalse(restored.getCanceled());
        assertEquals("AC", restored.getStatus());
        assertTrue(restored.isCanManageScore());
    }

    @Test
    void campusGrantRejectsOtherCampusEvenWithRecordViewSchool() {
        signIn(11L, 1L, PermKeys.RECORD_SCORE_MANAGE_CAMPUS, PermKeys.RECORD_VIEW_STAFF, PermKeys.RECORD_VIEW_SCHOOL);
        Record rec = submission(27105L, 34L, 2L, null);
        when(records.selectOne(any())).thenReturn(rec);

        assertThrows(AccessDeniedException.class, () -> service.cancelScore(27105L, true));
    }

    @Test
    void campusGrantRejectsActorWithoutCampus() {
        signIn(11L, null, PermKeys.RECORD_SCORE_MANAGE_CAMPUS, PermKeys.RECORD_VIEW_STAFF);
        Record rec = submission(27106L, 33L, 1L, null);
        when(records.selectOne(any())).thenReturn(rec);

        assertThrows(AccessDeniedException.class, () -> service.cancelScore(27106L, true));
    }

    @Test
    void generalScoreManageWithoutCampusGrantStillRejectsNonContestRecord() {
        signIn(11L, 1L, PermKeys.RECORD_SCORE_MANAGE, PermKeys.RECORD_VIEW_STAFF);
        Record rec = submission(27107L, 33L, 1L, null);
        when(records.selectOne(any())).thenReturn(rec);

        assertThrows(AccessDeniedException.class, () -> service.cancelScore(27107L, true));
    }

    @Test
    void getRecordSetsCanManageScoreTrueForOwnCampusWithCampusGrant() {
        signIn(11L, 1L, PermKeys.RECORD_SCORE_MANAGE_CAMPUS, PermKeys.RECORD_VIEW_STAFF);
        Record rec = submission(27108L, 33L, 1L, null);
        when(records.selectById(27108L)).thenReturn(rec);
        when(cases.selectList(any())).thenReturn(List.of());

        RecordDetailVO vo = service.getRecord(27108L);
        assertTrue(vo.isCanManageScore());
    }

    private void signIn(Long actorId, Long campusId, String... perms) {
        User user = new User();
        user.setId(actorId);
        user.setCampusId(campusId);
        when(users.selectById(actorId)).thenReturn(user);
        CurrentUser actor = new CurrentUser(actorId, "jyz", 0, 0, Set.of(perms));
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(actor, null, List.of()));
    }

    private Record submission(Long id, Long submitterId, Long submitterCampusId, Long contestId) {
        User submitter = new User();
        submitter.setId(submitterId);
        submitter.setUsername("student" + submitterId);
        submitter.setCampusId(submitterCampusId);
        when(users.selectById(submitterId)).thenReturn(submitter);

        Record rec = new Record();
        rec.setId(id);
        rec.setProblemId(332L);
        rec.setUserId(submitterId);
        rec.setContestId(contestId);
        rec.setLanguage("cpp");
        rec.setStatus("AC");
        rec.setScore(100);
        rec.setCanceled(false);
        return rec;
    }
}
