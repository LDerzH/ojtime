package com.ojtime.web.contest;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.clazz.CampusScope;
import com.ojtime.web.clazz.entity.ClazzMember;
import com.ojtime.web.clazz.mapper.ClazzMemberMapper;
import com.ojtime.web.common.ResourceNotFoundException;
import com.ojtime.web.contest.entity.Contest;
import com.ojtime.web.contest.entity.ContestClazz;
import com.ojtime.web.contest.entity.ContestParticipant;
import com.ojtime.web.contest.entity.ContestProblem;
import com.ojtime.web.contest.mapper.ContestClazzMapper;
import com.ojtime.web.contest.mapper.ContestMapper;
import com.ojtime.web.contest.mapper.ContestParticipantMapper;
import com.ojtime.web.contest.mapper.ContestProblemMapper;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 比赛/作业的「可见性 / 可写性 / 参赛资格」校验辅助。
 *
 * <p>从 {@link ContestService} 抽出，逻辑与异常口径保持完全一致（同包调用）。</p>
 */
@Component
public class ContestValidator {

    private final CampusScope campusScope;
    private final ContestMapper contestMapper;
    private final ContestParticipantMapper participantMapper;
    private final ClazzMemberMapper clazzMemberMapper;
    private final ContestProblemMapper contestProblemMapper;
    private final ContestClazzMapper contestClazzMapper;
    private final com.ojtime.web.role.RoleService roleService;

    ContestValidator(ContestMapper contestMapper,
                     ContestParticipantMapper participantMapper,
                     ClazzMemberMapper clazzMemberMapper,
                     ContestProblemMapper contestProblemMapper,
                     ContestClazzMapper contestClazzMapper,
                     com.ojtime.web.role.RoleService roleService, CampusScope campusScope) {
        this.campusScope = campusScope;
        this.contestClazzMapper = contestClazzMapper;
        this.roleService = roleService;
        this.contestMapper = contestMapper;
        this.participantMapper = participantMapper;
        this.clazzMemberMapper = clazzMemberMapper;
        this.contestProblemMapper = contestProblemMapper;
    }

    /** 取未删除的比赛，否则 404。 */
    public Contest requireContest(Long id) {
        Contest contest = contestMapper.selectById(id);
        if (contest == null || Boolean.TRUE.equals(contest.getDeleted())) {
            throw new ResourceNotFoundException("比赛不存在: id=" + id);
        }
        return contest;
    }

    /** 校验当前用户可写（owner 规则），返回比赛。 */
    Contest requireWritable(Long id) {
        CurrentUser cu = PermissionService.require(PermKeys.CONTEST_EDIT_OWN, "仅教师或管理员可执行该操作");
        Contest contest = requireContest(id);
        assertCanWrite(contest, cu);
        return contest;
    }

    /** 校验当前用户可见（公开 / 参与者 / 教师管理员），返回比赛。 */
    Contest requireVisible(Long id) {
        Contest contest = requireContest(id);
        CurrentUser cu = AuthUtils.currentUser();
        if (isVisibleTo(contest, cu)) {
            return contest;
        }
        throw new ResourceNotFoundException("比赛不存在: id=" + id);
    }

    /**
     * 比赛对指定用户是否可见（不抛异常）：staff / 公开比赛 / 参赛者。
     *
     * <p>供公告、文件等附属资源复用，与 {@link #requireVisible(Long)} 口径一致。</p>
     */
    public boolean isVisibleTo(Contest contest, CurrentUser cu) {
        if (contest == null || Boolean.TRUE.equals(contest.getDeleted())) {
            return false;
        }
        if (PermissionService.viewStaff(cu, PermKeys.CONTEST_VIEW_STAFF)) {
            return java.util.Objects.equals(contest.getOwnerId(), cu.id())
                    || campusScope.withinCampus(cu, contest.getCampusId(), PermKeys.CONTEST_VIEW_SCHOOL);
        }
        if (Boolean.TRUE.equals(contest.getIsPublic()) && "public".equals(contest.getAudience())) {
            return true;
        }
        if (cu == null) return false;
        return switch (contest.getAudience()) {
            case "school" -> true;
            case "campus" -> contest.getCampusId() != null
                    && contest.getCampusId().equals(campusScope.campusIdOf(cu));
            case "clazz" -> isEligible(contest, cu.id());
            default -> false;
        };
    }

    void assertCanWrite(Contest contest, CurrentUser cu) {
        if (PermissionService.has(cu, PermKeys.CONTEST_EDIT_ANY)
                && campusScope.withinCampus(cu, contest.getCampusId(), PermKeys.CONTEST_EDIT_SCHOOL)) {
            return;
        }
        if (contest.getOwnerId() != null && contest.getOwnerId().equals(cu.id())
                && PermissionService.has(cu, PermKeys.CONTEST_EDIT_OWN)) {
            return;
        }
        throw new AccessDeniedException("仅比赛创建者或管理员可修改该比赛");
    }

    boolean isParticipant(Long contestId, Long userId) {
        Long count = participantMapper.selectCount(new LambdaQueryWrapper<ContestParticipant>()
                .eq(ContestParticipant::getContestId, contestId)
                .eq(ContestParticipant::getUserId, userId));
        return count != null && count > 0;
    }

    /** 是否属于某班级（供班级范围参与判定）。 */
    boolean isClassMember(Long clazzId, Long userId) {
        if (clazzId == null || userId == null) {
            return false;
        }
        Long count = clazzMemberMapper.selectCount(new LambdaQueryWrapper<ClazzMember>()
                .eq(ClazzMember::getClazzId, clazzId)
                .eq(ClazzMember::getUserId, userId));
        return count != null && count > 0;
    }

    /** 学生是否可参与该比赛：显式报名/指定，或属于比赛圈定的班级。 */
    boolean isEligible(Contest contest, Long userId) {
        if (userId == null) return false;
        if (contest.isClassHomework()) {
            return contestClazzMapper.selectActiveClazzIds(contest.getId()).stream()
                    .anyMatch(id -> isClassMember(id, userId));
        }
        if (isParticipant(contest.getId(), userId)) {
            return true;
        }
        if (contest.isStudentHomework()) return false;
        // 旧单班列
        if (contest.getClazzId() != null && isClassMember(contest.getClazzId(), userId)) {
            return true;
        }
        // 多班关联表
        List<ContestClazz> links = contestClazzMapper.selectList(new LambdaQueryWrapper<ContestClazz>()
                .eq(ContestClazz::getContestId, contest.getId()));
        for (ContestClazz l : links) {
            if (isClassMember(l.getClazzId(), userId)) {
                return true;
            }
        }
        return false;
    }

    List<Long> homeworkClassStudents(Contest contest) {
        return contestClazzMapper.selectActiveClazzIds(contest.getId()).stream()
                .flatMap(id -> classMemberUserIds(id).stream()).distinct().toList();
    }

    /** 某班级的全部成员用户 id（供榜单聚合班级成员）。 */
    List<Long> classMemberUserIds(Long clazzId) {
        if (clazzId == null) {
            return List.of();
        }
        // 排除教师/管理员身份：班级成员里的老师不应进入榜单（默认）
        java.util.Set<Long> staff = roleService.staffUserIds();
        List<Long> ids = clazzMemberMapper.selectList(new LambdaQueryWrapper<ClazzMember>()
                        .eq(ClazzMember::getClazzId, clazzId))
                .stream().map(ClazzMember::getUserId).toList();
        if (staff == null || staff.isEmpty()) {
            return ids;
        }
        List<Long> out = new java.util.ArrayList<>();
        for (Long uid : ids) {
            if (!staff.contains(uid)) {
                out.add(uid);
            }
        }
        return out;
    }

    boolean problemInContest(Long contestId, Long problemId) {
        Long count = contestProblemMapper.selectCount(new LambdaQueryWrapper<ContestProblem>()
                .eq(ContestProblem::getContestId, contestId)
                .eq(ContestProblem::getProblemId, problemId));
        return count != null && count > 0;
    }

    /**
     * 校验当前用户能否以该题目参加该比赛提交（返回比赛实体）。
     * 教师/管理员跳过时间窗与参与校验（但题目仍须属于该比赛）。
     */
    Contest validateContestSubmit(Long contestId, Long problemId) {
        CurrentUser cu = AuthUtils.requireUser();
        Contest contest = requireContest(contestId);

        if (!isVisibleTo(contest, cu)) {
            throw new ResourceNotFoundException("比赛不存在: id=" + contestId);
        }
        if (!problemInContest(contestId, problemId)) {
            throw new IllegalArgumentException("该题目不属于此比赛: contest=" + contestId + " problem=" + problemId);
        }
        if (PermissionService.viewStaff(cu, PermKeys.CONTEST_VIEW_STAFF)) {
            return contest;
        }
        // 学生：必须先报名（或被指定 / 属于参赛班级），否则不能提交
        if (!isEligible(contest, cu.id())) {
            throw new AccessDeniedException("未报名该比赛（或不属于参赛班级），无法提交");
        }
        OffsetDateTime now = OffsetDateTime.now();
        if (contest.getBeginAt() != null && now.isBefore(contest.getBeginAt())) {
            throw new AccessDeniedException("比赛尚未开始");
        }
        // 阶段191：比赛结束后默认允许补交（不影响比赛成绩）；
        // 比赛设置里关掉「结束后允许补交」时保持原行为：直接拒绝。
        if (contest.getEndAt() != null && now.isAfter(contest.getEndAt()) && !allowsLateSubmit(contest)) {
            throw new AccessDeniedException("比赛已结束");
        }
        return contest;
    }

    /** 比赛是否允许结束后补交（列缺省视为允许）。 */
    static boolean allowsLateSubmit(Contest contest) {
        return contest.getAllowLateSubmit() == null || contest.getAllowLateSubmit();
    }
}
