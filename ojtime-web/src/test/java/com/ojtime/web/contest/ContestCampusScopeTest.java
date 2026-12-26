package com.ojtime.web.contest;

import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.clazz.CampusScope;
import com.ojtime.web.clazz.mapper.ClazzMemberMapper;
import com.ojtime.web.contest.entity.Contest;
import com.ojtime.web.contest.mapper.ContestClazzMapper;
import com.ojtime.web.contest.mapper.ContestMapper;
import com.ojtime.web.contest.mapper.ContestParticipantMapper;
import com.ojtime.web.contest.mapper.ContestProblemMapper;
import com.ojtime.web.record.entity.User;
import com.ojtime.web.record.mapper.UserMapper;
import com.ojtime.web.role.RoleService;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ContestCampusScopeTest {

    private final UserMapper users = mock(UserMapper.class);
    private final ContestValidator validator = new ContestValidator(mock(ContestMapper.class),
            mock(ContestParticipantMapper.class), mock(ClazzMemberMapper.class), mock(ContestProblemMapper.class),
            mock(ContestClazzMapper.class), mock(RoleService.class), new CampusScope(users));

    @Test
    void campusAndSchoolAudiencesHaveDifferentStudentVisibility() {
        CurrentUser local = user(11L, 1L);
        CurrentUser other = user(12L, 2L);

        Contest contest = new Contest();
        contest.setCampusId(1L);
        contest.setAudience("campus");
        contest.setIsPublic(true); // Even inconsistent older data must honor the narrower audience.

        assertTrue(validator.isVisibleTo(contest, local));
        assertFalse(validator.isVisibleTo(contest, other));
        assertFalse(validator.isVisibleTo(contest, null));

        contest.setAudience("school");
        assertTrue(validator.isVisibleTo(contest, other));
        assertFalse(validator.isVisibleTo(contest, null));

        contest.setAudience("public");
        assertTrue(validator.isVisibleTo(contest, null));
    }

    @Test
    void campusEditorCannotWriteAnotherCampusContest() {
        CurrentUser localEditor = user(11L, 1L, PermKeys.CONTEST_EDIT_ANY, PermKeys.CONTEST_VIEW_STAFF);
        CurrentUser noCampus = user(12L, null, PermKeys.CONTEST_EDIT_ANY, PermKeys.CONTEST_VIEW_STAFF);
        CurrentUser schoolEditor = user(13L, 1L, PermKeys.CONTEST_EDIT_ANY, PermKeys.CONTEST_EDIT_SCHOOL);

        Contest contest = new Contest();
        contest.setOwnerId(22L);
        contest.setCampusId(2L);
        contest.setAudience("campus");

        assertFalse(validator.isVisibleTo(contest, localEditor));
        assertFalse(validator.isVisibleTo(contest, noCampus));
        assertThrows(AccessDeniedException.class, () -> validator.assertCanWrite(contest, localEditor));
        assertDoesNotThrow(() -> validator.assertCanWrite(contest, schoolEditor));

        contest.setCampusId(1L);
        assertTrue(validator.isVisibleTo(contest, localEditor));
        assertDoesNotThrow(() -> validator.assertCanWrite(contest, localEditor));
    }

    private CurrentUser user(long id, Long campusId, String... permissions) {
        User user = new User();
        user.setCampusId(campusId);
        when(users.selectById(id)).thenReturn(user);
        return new CurrentUser(id, "user" + id, 0, 0, Set.of(permissions));
    }
}
