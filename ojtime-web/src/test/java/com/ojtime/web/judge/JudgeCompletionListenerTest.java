package com.ojtime.web.judge;

import com.ojtime.web.badge.BadgeService;
import com.ojtime.web.coin.CoinService;
import com.ojtime.web.plan.service.PlanJudgeService;
import com.ojtime.web.problem.entity.Problem;
import com.ojtime.web.problem.mapper.ProblemMapper;
import com.ojtime.web.specialty.SpecialtyTrainingService;
import org.junit.jupiter.api.Test;

import static org.mockito.Mockito.*;

class JudgeCompletionListenerTest {
    private final ProblemMapper problems = mock(ProblemMapper.class);
    private final CoinService coins = mock(CoinService.class);
    private final BadgeService badges = mock(BadgeService.class);
    private final SpecialtyTrainingService specialty = mock(SpecialtyTrainingService.class);
    private final PlanJudgeService plans = mock(PlanJudgeService.class);
    private final JudgeCompletionListener listener =
            new JudgeCompletionListener(problems, coins, badges, specialty, plans);

    @Test
    void failuresDoNotSkipSubsequentCallbacks() {
        when(problems.selectById(2L)).thenReturn(new Problem());
        doThrow(new IllegalStateException("coin failed")).when(coins).awardFirstAc(3L, 2L, false, null, 1L);
        doThrow(new IllegalStateException("specialty failed")).when(specialty).onJudgeFinished(1L);
        listener.onCompleted(new JudgeCompleted(1L, 2L, 3L, null, "AC"));
        verify(coins).awardFirstAc(3L, 2L, false, null, 1L);
        verify(badges).awardAfterAcQuietly(3L);
        verify(specialty).onJudgeFinished(1L);
        verify(plans).onJudgeFinished(1L);
    }

    @Test
    void ownProblemDoesNotGrantRewardsButStillAdvancesTraining() {
        Problem problem = new Problem();
        problem.setOwnerId(3L);
        when(problems.selectById(2L)).thenReturn(problem);
        listener.onCompleted(new JudgeCompleted(1L, 2L, 3L, null, "AC"));
        verifyNoInteractions(coins, badges);
        verify(specialty).onJudgeFinished(1L);
        verify(plans).onJudgeFinished(1L);
    }

    @Test
    void contestRewardsKeepTheirContextAndSkipPracticeProgress() {
        when(problems.selectById(2L)).thenReturn(new Problem());
        listener.onCompleted(new JudgeCompleted(1L, 2L, 3L, 4L, "AC"));
        verify(coins).awardFirstAc(3L, 2L, true, 4L, 1L);
        verify(badges).awardAfterAcQuietly(3L);
        verifyNoInteractions(specialty);
        verify(plans).onJudgeFinished(1L);
    }

    @Test
    void failedAttemptOnlyUpdatesThePlan() {
        listener.onCompleted(new JudgeCompleted(1L, 2L, 3L, 4L, "WA"));
        verifyNoInteractions(problems, coins, badges, specialty);
        verify(plans).onJudgeFinished(1L);
    }
}
