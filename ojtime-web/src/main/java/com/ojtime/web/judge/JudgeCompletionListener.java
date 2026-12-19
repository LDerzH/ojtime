package com.ojtime.web.judge;

import com.ojtime.web.badge.BadgeService;
import com.ojtime.web.coin.CoinService;
import com.ojtime.web.plan.service.PlanJudgeService;
import com.ojtime.web.problem.entity.Problem;
import com.ojtime.web.problem.mapper.ProblemMapper;
import com.ojtime.web.specialty.SpecialtyTrainingService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** 这些更新各自处理事务和幂等性。某项失败时仍继续其余更新。 */
@Component
public class JudgeCompletionListener {
    private static final Logger log = LoggerFactory.getLogger(JudgeCompletionListener.class);

    private final ProblemMapper problems;
    private final CoinService coins;
    private final BadgeService badges;
    private final SpecialtyTrainingService specialty;
    private final PlanJudgeService plans;

    public JudgeCompletionListener(ProblemMapper problems, CoinService coins, BadgeService badges,
                                   SpecialtyTrainingService specialty, PlanJudgeService plans) {
        this.problems = problems;
        this.coins = coins;
        this.badges = badges;
        this.specialty = specialty;
        this.plans = plans;
    }

    @EventListener
    public void onCompleted(JudgeCompleted result) {
        if ("AC".equals(result.status())) {
            run(result, "通过奖励", () -> award(result));
            if (result.contestId() == null) {
                run(result, "专项训练", () -> specialty.onJudgeFinished(result.recordId()));
            }
        }
        run(result, "学习规划", () -> plans.onJudgeFinished(result.recordId()));
    }

    private void award(JudgeCompleted result) {
        Problem problem = problems.selectById(result.problemId());
        if (problem == null || result.userId().equals(problem.getOwnerId())) return;
        run(result, "首次通过哇点", () -> coins.awardFirstAc(result.userId(), result.problemId(),
                result.contestId() != null, result.contestId(), result.recordId()));
        run(result, "成就徽章", () -> badges.awardAfterAcQuietly(result.userId()));
    }

    private void run(JudgeCompleted result, String action, Runnable callback) {
        try {
            callback.run();
        } catch (RuntimeException ex) {
            log.warn("判题后更新失败 action={} record={}", action, result.recordId(), ex);
        }
    }
}
