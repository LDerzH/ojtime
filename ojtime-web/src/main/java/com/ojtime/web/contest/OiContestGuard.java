package com.ojtime.web.contest;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.contest.entity.ContestProblem;
import com.ojtime.web.contest.mapper.ContestProblemMapper;
import org.springframework.stereotype.Component;

/**
 * OI 赛制「赛中盲测」判定器（服务端自主判定，不信任前端传参）。
 *
 * <p>背景：OI 比赛进行中，选手不应看到自己的判题结果、题目标签、题解与讨论内容。
 * 若把这些判定交给前端（如依赖 URL 上的 {@code contestId}），学生删掉参数即可绕过。</p>
 *
 * <p>本类统一提供「这道题是否在某场进行中的 OI 比赛里」的判定，
 * 供题目详情、题解列表、讨论列表、AI 问答等入口复用。</p>
 *
 * <p>教师/管理员（{@code problem.view.staff}）不受限制。</p>
 */
@Component
public class OiContestGuard {

    private final ContestProblemMapper contestProblemMapper;

    public OiContestGuard(ContestProblemMapper contestProblemMapper) {
        this.contestProblemMapper = contestProblemMapper;
    }

    /**
     * 当前登录用户是否应受盲测限制（非教师/管理员）。
     *
     * <p>未登录也返回 true：游客在比赛中同样不该看到题解/标签。</p>
     */
    public boolean shouldBlind() {
        CurrentUser cu = AuthUtils.currentUser();
        if (cu == null) {
            return true;
        }
        return !PermissionService.viewStaff(cu, PermKeys.PROBLEM_VIEW_STAFF);
    }

    /**
     * 该题目是否属于「任意一场进行中的 OI 比赛」。
     *
     * <p>进行中 = 未删除 && rule = 'OI' && 已开赛（begin_at 为空或已到）
     * && 未结束（end_at 为空或未到）。</p>
     */
    public boolean isProblemInRunningOiContest(Long problemId) {
        if (problemId == null) {
            return false;
        }
        Long cnt = contestProblemMapper.selectCount(
                new LambdaQueryWrapper<ContestProblem>()
                        .eq(ContestProblem::getProblemId, problemId)
                        .inSql(ContestProblem::getContestId,
                                "SELECT id FROM contest WHERE deleted = false AND rule = 'OI' "
                                        + "AND (begin_at IS NULL OR begin_at <= now()) "
                                        + "AND (end_at IS NULL OR end_at > now())"));
        return cnt != null && cnt > 0;
    }

    /**
     * 组合判定：当前用户是否应在此题目上进入盲测。
     *
     * <p>等价于「应受盲测限制」且「题目在进行中的 OI 比赛里」。</p>
     */
    public boolean isBlindForProblem(Long problemId) {
        return shouldBlind() && isProblemInRunningOiContest(problemId);
    }

    /**
     * 该题目是否处于「未结束的比赛」中（不区分赛制）。
     *
     * <p>用于题解 / 讨论的封存。</p>
     *
     * <p>未结束 = 未删除 && (end_at 为空 或 end_at &gt; now())。
     * 未开赛也算在内（更早封存，符合预期）。</p>
     */
    public String unfinishedForViewer(String alias) {
        CurrentUser viewer = AuthUtils.currentUser();
        long uid = viewer == null ? -1L : viewer.id();
        return "(" + alias + ".journey_student_id IS NULL OR " + alias + ".journey_student_id=" + uid + ")";
    }

    public boolean isProblemInUnfinishedContest(Long problemId) {
        if (problemId == null) {
            return false;
        }
        Long cnt = contestProblemMapper.selectCount(
                new LambdaQueryWrapper<ContestProblem>()
                        .eq(ContestProblem::getProblemId, problemId)
                        .inSql(ContestProblem::getContestId,
                                "SELECT id FROM contest WHERE deleted = false "
                                        + "AND " + unfinishedForViewer("contest") + " "
                                        + "AND (end_at IS NULL OR end_at > now())"));
        return cnt != null && cnt > 0;
    }

    /**
     * 题解 / 讨论封存判定：<b>非 staff 用户在比赛未结束期间不能看题解与讨论</b>。
     *
     * <p>2026-10-22 站长明确：教师与管理员<b>放行</b>（便于赛中巡视与事后复盘），
     * 仅对选手/游客封存，避免泄题。</p>
     */
    public boolean shouldHideSolutionsAndDiscussions(Long problemId) {
        return shouldBlind() && isProblemInUnfinishedContest(problemId);
    }
}
