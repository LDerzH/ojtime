package com.ojtime.web.clazz;

import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.clazz.mapper.ClazzFeatureMapper;
import com.ojtime.web.discussion.DiscussionController;
import com.ojtime.web.discussion.DiscussionService;
import com.ojtime.web.reaction.ReactionController;
import com.ojtime.web.reaction.ReactionService;
import com.ojtime.web.solution.SolutionController;
import com.ojtime.web.solution.SolutionReplyService;
import com.ojtime.web.solution.SolutionService;
import com.ojtime.web.solution.dto.SolutionDetailVO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.Set;

import static com.ojtime.web.clazz.ClazzFeatureService.FEATURE_COMMUNITY_WRITE;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ClazzCommunityReadOnlyTest {
    private final ClazzFeatureMapper mapper = mock(ClazzFeatureMapper.class);
    private final ClazzFeatureService features = new ClazzFeatureService(mapper, mock(JdbcTemplate.class));
    private final DiscussionService discussions = mock(DiscussionService.class);
    private final SolutionService solutions = mock(SolutionService.class);
    private final SolutionReplyService replies = mock(SolutionReplyService.class);
    private final ReactionService reactions = mock(ReactionService.class);
    private final DiscussionController discussion = new DiscussionController(discussions, features);
    private final SolutionController solution = new SolutionController(solutions, replies, features);
    private final ReactionController reaction = new ReactionController(reactions, solutions, features);

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void restrictedClassCannotWriteThroughDiscussionSolutionOrReactionEndpoints() {
        login(7L, Set.of(PermKeys.DISCUSS_POST, PermKeys.SOLUTION_POST));
        when(mapper.enabledForStudent(7L, FEATURE_COMMUNITY_WRITE, true)).thenReturn(false);

        assertThrows(AccessDeniedException.class, () -> discussion.create(null));
        assertThrows(AccessDeniedException.class, () -> discussion.update(1L, null));
        assertThrows(AccessDeniedException.class, () -> discussion.delete(1L));
        assertThrows(AccessDeniedException.class, () -> discussion.createReply(1L, null));
        assertThrows(AccessDeniedException.class, () -> discussion.updateReply(1L, 2L, null));
        assertThrows(AccessDeniedException.class, () -> discussion.deleteReply(1L, 2L));
        assertThrows(AccessDeniedException.class, () -> discussion.rollback(1L, 1));
        assertThrows(AccessDeniedException.class, () -> discussion.replyRollback(1L, 2L, 1));
        assertThrows(AccessDeniedException.class, () -> solution.create(null));
        assertThrows(AccessDeniedException.class, () -> solution.update(1L, null));
        assertThrows(AccessDeniedException.class, () -> solution.delete(1L));
        assertThrows(AccessDeniedException.class, () -> solution.createReply(1L, null));
        assertThrows(AccessDeniedException.class, () -> solution.updateReply(1L, 2L, null));
        assertThrows(AccessDeniedException.class, () -> solution.deleteReply(1L, 2L));
        assertThrows(AccessDeniedException.class, () -> solution.rollback(1L, 1));
        assertThrows(AccessDeniedException.class, () -> reaction.toggle("solution", 1L));
        assertThrows(AccessDeniedException.class, () -> reaction.toggle("discussion", 1L));
        verifyNoInteractions(discussions, solutions, replies, reactions);

        discussion.get(1L, 1, 20, false);
        discussion.get(1L, 2, 20, true);
        when(solutions.get(1L)).thenReturn(new SolutionDetailVO());
        solution.get(1L);
        verify(discussions).get(1L, 1, 20, false);
        verify(discussions).get(1L, 2, 20, true);
        verify(replies).listForSolution(1L);
    }

    @Test
    void teacherAndStudentFromWritableClassStillReachExistingPermissionChecks() {
        login(7L, Set.of(PermKeys.DISCUSS_POST));
        when(mapper.enabledForStudent(7L, FEATURE_COMMUNITY_WRITE, true)).thenReturn(true);
        discussion.create(null);
        verify(discussions).create(null);

        login(8L, Set.of(PermKeys.IDENTITY_TEACHER));
        solution.create(null);
        verify(solutions).create(null);
    }

    private void login(long id, Set<String> permissions) {
        var user = new CurrentUser(id, "fixture", 0, 0, permissions);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(user, null, Set.of()));
    }
}
