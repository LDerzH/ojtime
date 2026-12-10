package com.ojtime.web.plan.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.ojtime.web.plan.entity.ProblemGap;
import com.ojtime.web.plan.entity.ProblemKp;
import com.ojtime.web.plan.entity.StudentKp;
import com.ojtime.web.plan.entity.TaskItem;
import com.ojtime.web.plan.enums.AidLevel;
import com.ojtime.web.plan.enums.KpLevel;
import com.ojtime.web.plan.enums.KpState;
import com.ojtime.web.plan.enums.LogReason;
import com.ojtime.web.plan.mapper.PlanLockMapper;
import com.ojtime.web.plan.mapper.PlanPickMapper;
import com.ojtime.web.plan.mapper.ProblemGapMapper;
import com.ojtime.web.plan.mapper.ProblemKpMapper;
import com.ojtime.web.plan.mapper.StudentKpMapper;
import com.ojtime.web.plan.mapper.StudentKpSolveMapper;
import com.ojtime.web.plan.mapper.TaskGroupMapper;
import com.ojtime.web.plan.mapper.TaskItemMapper;
import com.ojtime.web.plan.setting.PlanSettings;
import com.ojtime.web.record.entity.Record;
import com.ojtime.web.record.mapper.RecordMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;

/**
 * 评测完成 → 学习规划状态机回调（方案 §4.1 / §4.4，B5）。
 *
 * <p>挂接点只有两个（JudgeDispatcher）：{code applyResult}（normal+answer 终态回写后）
 * 与 {code applyObjectiveResult}（objective 题）；SE/WA 直写路径不挂。
 * 调用侧 try-catch 包死，本服务异常绝不影响判题主流程。</p>
 *
 * <p>本方法开 {@link Propagation#REQUIRES_NEW} 独立事务（applyResult 本身无事务），
 * 入口先取学生级事务咨询锁，同事务完成 task_item / student_kp / 台账 / 日志四写，
 * 锁随事务提交自动释放。</p>
 *
 * <p>幂等：student_kp_solve 唯一键（一题一生只入账一次）+ task_item 条件更新
 * （只认 todo → ac）+ 日志以 submission_id 关联；重测二次回调不重复计数。</p>
 */
@Service
public class PlanJudgeService {

    private static final Logger log = LoggerFactory.getLogger(PlanJudgeService.class);

    private final RecordMapper recordMapper;
    private final PlanLockMapper planLockMapper;
    private final ProblemKpMapper problemKpMapper;
    private final StudentKpMapper studentKpMapper;
    private final StudentKpSolveMapper studentKpSolveMapper;
    private final TaskItemMapper taskItemMapper;
    private final TaskGroupMapper taskGroupMapper;
    private final ProblemGapMapper problemGapMapper;
    private final PlanPickMapper planPickMapper;
    private final StudentKpStateService stateService;
    private final PlanSettings planSettings;

    public PlanJudgeService(RecordMapper recordMapper,
                            PlanLockMapper planLockMapper,
                            ProblemKpMapper problemKpMapper,
                            StudentKpMapper studentKpMapper,
                            StudentKpSolveMapper studentKpSolveMapper,
                            TaskItemMapper taskItemMapper,
                            TaskGroupMapper taskGroupMapper,
                            ProblemGapMapper problemGapMapper,
                            PlanPickMapper planPickMapper,
                            StudentKpStateService stateService,
                            PlanSettings planSettings) {
        this.recordMapper = recordMapper;
        this.planLockMapper = planLockMapper;
        this.problemKpMapper = problemKpMapper;
        this.studentKpMapper = studentKpMapper;
        this.studentKpSolveMapper = studentKpSolveMapper;
        this.taskItemMapper = taskItemMapper;
        this.taskGroupMapper = taskGroupMapper;
        this.problemGapMapper = problemGapMapper;
        this.planPickMapper = planPickMapper;
        this.stateService = stateService;
        this.planSettings = planSettings;
    }

    /**
     * 判题终态回调入口。任何异常由调用侧（JudgeDispatcher）吞掉，
     * 本方法内部也做防御性日志，不向上抛业务之外的错误。
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void onJudgeFinished(Long recordId) {
        Record record = recordMapper.selectById(recordId);
        if (record == null || record.getUserId() == null || record.getProblemId() == null) {
            return;
        }
        Long studentId = record.getUserId();
        Long problemId = record.getProblemId();

        // 学生级串行锁（双参均 ::int，见 PlanLockMapper 注释）
        planLockMapper.lockStudent(PlanLockMapper.PLAN_LOCK_KEY, studentId);

        ProblemKp label = problemKpMapper.selectOne(new LambdaQueryWrapper<ProblemKp>()
                .eq(ProblemKp::getProblemId, problemId));
        if (label == null) {
            // 未标注题不进状态机（作业/题单无标注题同样忽略）
            return;
        }
        Long kpId = label.getKpId();
        String level = label.getLevel();

        boolean isAc = "AC".equals(record.getStatus());
        String aid = record.getAidLevelAtSubmit() == null ? AidLevel.NONE : record.getAidLevelAtSubmit();
        // 第一步 aid 恒 none；「自己做出」= AC 且无帮助
        boolean selfMade = isAc && AidLevel.NONE.equals(aid);

        // 1) 任务组 item 终态（只认 todo → ac，ac 终态不可逆；非 AC 不改 item）
        TaskItem item = taskItemMapper.findOpenTodoByProblem(studentId, problemId);
        boolean retestItem = item != null && Boolean.TRUE.equals(item.getIsRetest());
        if (item != null && isAc) {
            int affected = taskItemMapper.markAcIfTodo(item.getId());
            if (affected > 0) {
                taskGroupMapper.finishIfAllDone(item.getGroupId());
            }
        }

        // 2) 「自己做出」入账（作业/题单/比赛/任务组统一入口，对齐点 1）
        StudentKp skp = stateService.selectOrCreate(studentId, kpId);
        if (selfMade) {
            int inserted = studentKpSolveMapper.insertIgnore(
                    studentId, problemId, kpId, level, recordId);
            if (inserted > 0) {
                // 实际入账才累加；重测/重复回调冲突跳过，绝不重复计数
                skp.setSolved(nz(skp.getSolved()) + 1);
                if (KpLevel.ADV.equals(level)) {
                    skp.setSolvedAdv(nz(skp.getSolvedAdv()) + 1);
                }
                skp.setFailStreak(0); // 任何一题自己做出，连续没做出归零
                studentKpMapper.updateById(skp);
            }
        } else if (isAc && !AidLevel.NONE.equals(aid) && !retestItem) {
            // 看帮助后 AC = 没做出（第二步帮助体系上线后生效，分支先就位）。
            // 复测项例外：复测带帮助 AC 走 retestFailFromJudge，方案 §4.1 要求
            // fail_streak「不变」，此处绝不能再加 1（否则会变成 +2 语义）。
            skp.setFailStreak(nz(skp.getFailStreak()) + 1);
            studentKpMapper.updateById(skp);
        }

        // 3) 状态迁移（仅在 skp 行锁内判断；changeState 是唯一迁移收口）
        switch (skp.getState()) {
            case KpState.LEARNING -> handleLearning(skp, recordId);
            case KpState.RETEST -> handleRetest(skp, item != null && retestItem, isAc, selfMade, recordId);
            case KpState.UNLEARNED -> {
                // 评测不直接开放，交给末尾 openDownstream 按讲授/前置规则处理
            }
            case KpState.MASTERED -> {
                // 掌握点练习不改变状态
            }
            default -> log.warn("未知 student_kp.state={} student={} kp={}", skp.getState(), studentId, kpId);
        }

        // 4) 下游开放检查（任何事件后都跑；全量防御性检查）
        stateService.openDownstream(studentId, null, null, "评测回调触发下游开放检查");
    }

    /** learning：满足自己做出题数（含提高题要求）→ retest，并写参数化到期点。 */
    private void handleLearning(StudentKp skp, Long recordId) {
        int solvedRequired = planSettings.retestSolvedRequired();
        int advRequired = planSettings.retestAdvRequired();
        int advRequiredNow = advRequired;

        // 提高题池为空且尚未满足提高题要求：降级为 0 并登记缺题（方案 §4.1 / 验收 8）
        long advPool = planPickMapper.countAdvPool(skp.getStudentId(), skp.getKpId());
        if (advPool == 0 && nz(skp.getSolvedAdv()) < advRequired) {
            advRequiredNow = 0;
            registerGap(skp.getKpId(), KpLevel.ADV);
        }

        if (nz(skp.getSolved()) >= solvedRequired && nz(skp.getSolvedAdv()) >= advRequiredNow) {
            stateService.changeState(skp, KpState.RETEST, LogReason.JUDGE, null, recordId, null);
            // 到期点 = 现在 + 参数化间隔天数（测试可把 plan.retest.interval-days 调 0，不改系统时钟）
            OffsetDateTime due = OffsetDateTime.now().plusDays(planSettings.retestIntervalDays());
            skp.setRetestDueAt(due);
            studentKpMapper.updateById(skp);
        }
    }

    /** retest：仅复测项事件驱动；selfMade → mastered，带帮助 AC → retestFail（放弃在 give-up 接口）。 */
    private void handleRetest(StudentKp skp, boolean isRetestItem, boolean isAc,
                              boolean selfMade, Long recordId) {
        if (!isRetestItem) {
            return;
        }
        if (selfMade) {
            stateService.changeState(skp, KpState.MASTERED, LogReason.JUDGE, null, recordId, null);
        } else if (isAc) {
            // 带帮助 AC：复测失败同口径（回 learning、solved/solved_adv 清零、fail_streak 不变）
            stateService.retestFailFromJudge(skp.getStudentId(), skp.getKpId(), recordId);
        }
        // 复测项 WA（非终态）不触发任何迁移
    }

    /** 缺题登记：open upsert + distinct 在学学生重算 student_count。 */
    private void registerGap(Long kpId, String level) {
        problemGapMapper.insertOpenIgnore(kpId, level);
        problemGapMapper.recomputeStudentCount(kpId, level);
        ProblemGap gap = problemGapMapper.findOpen(kpId, level);
        log.info("学习规划缺题登记 kp={} level={} studentCount={}",
                kpId, level, gap == null ? null : gap.getStudentCount());
    }

    private static int nz(Integer v) {
        return v == null ? 0 : v;
    }
}
