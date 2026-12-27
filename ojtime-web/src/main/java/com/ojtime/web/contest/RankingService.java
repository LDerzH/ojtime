package com.ojtime.web.contest;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.auth.perm.RealnameMasker;
import com.ojtime.web.contest.dto.RankingCellVO;
import com.ojtime.web.contest.dto.RankingProblemVO;
import com.ojtime.web.contest.dto.RankingRowVO;
import com.ojtime.web.contest.dto.RankingVO;
import com.ojtime.web.contest.entity.Contest;
import com.ojtime.web.contest.entity.ContestExcludedUser;
import com.ojtime.web.contest.entity.ContestParticipant;
import com.ojtime.web.contest.entity.ContestProblem;
import com.ojtime.web.clazz.ClazzGroupService;
import com.ojtime.web.clazz.entity.Clazz;
import com.ojtime.web.clazz.entity.ClazzMember;
import com.ojtime.web.clazz.mapper.ClazzMapper;
import com.ojtime.web.clazz.mapper.ClazzMemberMapper;
import com.ojtime.web.common.ResourceNotFoundException;
import com.ojtime.web.contest.mapper.ContestExcludedUserMapper;
import com.ojtime.web.contest.mapper.ContestMapper;
import com.ojtime.web.contest.mapper.ContestParticipantMapper;
import com.ojtime.web.contest.mapper.ContestProblemMapper;
import com.ojtime.judge.score.SubtaskConfig;
import com.ojtime.web.problem.entity.Problem;
import com.ojtime.web.problem.entity.ProblemData;
import com.ojtime.web.problem.mapper.ProblemDataMapper;
import com.ojtime.web.problem.mapper.ProblemMapper;
import com.ojtime.web.problem.SubtaskSupport;
import com.ojtime.web.record.entity.Record;
import com.ojtime.web.record.entity.User;
import com.ojtime.web.record.mapper.RecordMapper;
import com.ojtime.web.record.mapper.UserMapper;
import com.ojtime.web.role.UserRoleService;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 榜单服务：按比赛规则（ACM 罚时 / OI 封榜 / IOI 实时 / 乐多衰减）聚合参赛者提交。
 *
 * <p>规则：</p>
 * <ul>
 *   <li>ACM：按解出题数降序、总罚时升序。罚时 = Σ(首次 AC 距开赛分钟数 + 20 × 首次 AC 前的错误次数)。实时榜。</li>
 *   <li>OI：按总分降序（总分 = Σ 各题得分，每题得分 = 取最高分提交后按题目总分折算）。<b>封榜</b>（可选，
 *       由 {@code contest.lock_at} 决定）：配置了封榜时刻时，非 staff/owner 在「封榜时刻 ~ 比赛结束」
 *       窗口内看到的是<b>封榜时刻的快照</b>（忽略封榜后提交），比赛结束后自动解封显示最终榜单；
 *       未配置封榜时刻则不封榜（榜单实时），对任意赛制均适用。</li>
 *   <li>IOI：按总分降序，实时榜，同题取最高分。</li>
 *   <li>LEDO（乐多/CF 衰减）：按总分降序；每题得分 = 最高得分 × (1 − 0.5 × 已过时间占比)，实时榜。</li>
 *   <li>仅统计终态提交（WAITING/JUDGING 等过程态不参与）。</li>
 * </ul>
 */
@Service
public class RankingService {

    private static final Set<String> FINAL_STATUSES = Set.of("AC", "WA", "TLE", "MLE", "RE", "CE", "SE");
    private static final Set<String> PENALTY_STATUSES = Set.of("WA", "TLE", "MLE", "RE");

    /** 按总分（取每题最高分）排名、不封榜的赛制：OI 封榜、IOI 实时、LEDO 实时衰减。 */
    private static final Set<String> SCORE_RULES = Set.of("OI", "IOI", "LEDO");

    private final ContestService contestService;
    private final ContestMapper contestMapper;
    private final ContestProblemMapper contestProblemMapper;
    private final ContestParticipantMapper participantMapper;
    private final ContestExcludedUserMapper excludedUserMapper;
    private final RecordMapper recordMapper;
    private final UserMapper userMapper;
    private final ProblemMapper problemMapper;

    private final ProblemDataMapper problemDataMapper;

    private final RealnameMasker realnameMasker;
    private final ClazzGroupService clazzGroupService;

    private final ClazzMemberMapper clazzMemberMapper;
    private final ClazzMapper clazzMapper;
    private final UserRoleService userRoleService;

    public RankingService(
                      RealnameMasker realnameMasker,
                      ClazzGroupService clazzGroupService,
                      ClazzMemberMapper clazzMemberMapper,
                      ClazzMapper clazzMapper,
                      UserRoleService userRoleService,
                      ContestService contestService,
                          ContestMapper contestMapper,
                          ContestProblemMapper contestProblemMapper,
                          ContestParticipantMapper participantMapper,
                          ContestExcludedUserMapper excludedUserMapper,
                          RecordMapper recordMapper,
                          UserMapper userMapper,
                          ProblemMapper problemMapper,
                          ProblemDataMapper problemDataMapper) {

        this.realnameMasker = realnameMasker;
        this.clazzGroupService = clazzGroupService;
        this.clazzMemberMapper = clazzMemberMapper;
        this.clazzMapper = clazzMapper;
        this.userRoleService = userRoleService;
        this.contestService = contestService;
        this.contestMapper = contestMapper;
        this.contestProblemMapper = contestProblemMapper;
        this.participantMapper = participantMapper;
        this.excludedUserMapper = excludedUserMapper;
        this.recordMapper = recordMapper;
        this.userMapper = userMapper;
        this.problemMapper = problemMapper;
        this.problemDataMapper = problemDataMapper;
    }

    public RankingVO ranking(Long contestId) {
        return ranking(contestId, null);
    }

    /**
     * 榜单（可按校区筛选，多校区改造 P3b）。
     *
     * @param campusId 可选：只看该校区的参赛者（校区榜）；null = 总榜
     */
    public RankingVO ranking(Long contestId, Long campusId) {
        Contest contest = contestService.requireVisible(contestId);
        // 榜单仅对立 staff 或参赛者本人可见，避免游客/非参赛学生围观
        CurrentUser viewer = AuthUtils.currentUser();
        boolean staff = PermissionService.viewStaff(viewer, PermKeys.CONTEST_VIEW_STAFF);
        boolean eligible = viewer != null && contestService.isEligibleFor(contest, viewer.id());
        if (!staff && !eligible) {
            throw new org.springframework.security.access.AccessDeniedException(
                    "无权查看该比赛的榜单");
        }
        if (!staff && "running".equals(ContestSupport.computeStatus(contest))
                && Boolean.FALSE.equals(contest.getShowRanking())) {
            throw new org.springframework.security.access.AccessDeniedException(
                    "比赛进行中暂不开放榜单");
        }
        return computeRanking(contest, true, false, campusId);
    }

    /**
     * 榜单（内部结算视角）：<b>不校验可见性、不套用封榜</b>，供天梯结算等系统任务按最终成绩取全部参赛者排名。
     */
    public RankingVO rankingInternal(Long contestId) {
        Contest contest = contestMapper.selectById(contestId);
        if (contest == null || Boolean.TRUE.equals(contest.getDeleted())) {
            throw new ResourceNotFoundException("比赛不存在: id=" + contestId);
        }
        return computeRanking(contest, false, false, null);
    }

    /** 学情分析包含不计榜的参赛者，调用方负责鉴权。 */
    public RankingVO rankingForAnalysis(Contest contest) {
        return computeRanking(contest, false, true, null);
    }

    private RankingVO computeRanking(Contest contest, boolean allowFreeze, boolean includeUnranked,
                                     Long campusFilter) {
        Long contestId = contest.getId();
        // 作业（homework）没有「赛制」概念：一律按分计分（OI 口径，统计各测试点实得分数），
        // 不受 contest.rule 字段影响；比赛（contest）仍按 rule 区分 ACM / OI / IOI / LEDO。
        String rule = "homework".equalsIgnoreCase(contest.getKind())
                ? "OI"
                : (contest.getRule() == null ? "ACM" : contest.getRule().toUpperCase());

        OffsetDateTime now = OffsetDateTime.now();
        CurrentUser cu = AuthUtils.currentUser();
        // 赛时看实时榜单用专用权限 contest.ranking.staff：
        // 与 contest.view.staff（查看非公开比赛）拆开，后者与「比赛管理员」等角色捆绑，
        // 不应连带获得在赛时看榜单的能力。
        boolean staff = PermissionService.viewStaff(cu, PermKeys.CONTEST_RANKING_STAFF);
        boolean owner = cu != null && contest.getOwnerId() != null && contest.getOwnerId().equals(cu.id());

        OffsetDateTime endAt = contest.getEndAt();
        OffsetDateTime lockAt = contest.getLockAt();

        // 快照式封榜：配置了封榜时刻，且已到点、比赛尚未结束。仅对非 staff / 非 owner 生效。
        boolean inFreezeWindow = lockAt != null && endAt != null
                && !now.isBefore(lockAt) && now.isBefore(endAt);
        boolean freezeView = allowFreeze && inFreezeWindow && !staff && !owner;
        // 封榜快照口径：只统计封榜时刻之前的提交；null = 不过滤（实时/最终榜）
        OffsetDateTime cutoff = freezeView ? lockAt : null;

        List<ContestProblem> cps = contestProblemMapper.selectList(
                new LambdaQueryWrapper<ContestProblem>()
                        .eq(ContestProblem::getContestId, contestId)
                        .orderByAsc(ContestProblem::getDisplayOrder));

        List<Record> allRecords = recordMapper.selectList(
                new LambdaQueryWrapper<Record>()
                        .eq(Record::getContestId, contestId)
                        .eq(Record::getCanceled, false)
                        .orderByAsc(Record::getCreatedAt));
        // ⚠️ 赛内提交必须以「提交时间落在比赛区间内」为准，不能只看 contest_id：
        // 比赛结束后从比赛页进题再交，仍然会带上 contest_id，若直接当赛内成绩
        // 会把赛后补交算成比赛分（孙业珊 2026-10-20 交的那次就是这种，比赛 10-16 已结束）。
        // 这类「赛区间外的带 contest_id 提交」一律归入赛后补交（afterContestBestMap）。
        if (contest.getBeginAt() != null) {
            final OffsetDateTime begin = contest.getBeginAt();
            allRecords = allRecords.stream()
                    .filter(r -> r.getCreatedAt() == null || !r.getCreatedAt().isBefore(begin))
                    .toList();
        }
        if (endAt != null) {
            final OffsetDateTime end = endAt;
            allRecords = allRecords.stream()
                    .filter(r -> r.getCreatedAt() == null || !r.getCreatedAt().isAfter(end))
                    .toList();
        }
        // 封榜快照：丢弃封榜时刻及之后的提交，冻结在封榜那一刻的榜单
        if (cutoff != null) {
            final OffsetDateTime c = cutoff;
            allRecords = allRecords.stream()
                    .filter(r -> r.getCreatedAt() == null || r.getCreatedAt().isBefore(c))
                    .toList();
        }
        List<Record> records = allRecords.stream()
                .filter(r -> r.getStatus() == null || FINAL_STATUSES.contains(r.getStatus()))
                .toList();

        // 参与者集合：显式报名者（仅 ranked=true） + 有提交者；再剔除「踢出（排除）」与 ranked=false 用户。
        // 阶段183：ranked=false 优先（无论其是靠报名还是靠提交进入榜单）；被踢出者（排除名单）一律剔除。
        Set<Long> excludedUserIds = new LinkedHashSet<>();
        for (ContestExcludedUser ex : excludedUserMapper.selectList(
                new LambdaQueryWrapper<ContestExcludedUser>().eq(ContestExcludedUser::getContestId, contestId))) {
            excludedUserIds.add(ex.getUserId());
        }
        Set<Long> unrankedUserIds = new LinkedHashSet<>();
        Set<Long> invitedUserIds = new LinkedHashSet<>();
        Set<Long> userIds = new LinkedHashSet<>();
        for (ContestParticipant cp : participantMapper.selectList(
                new LambdaQueryWrapper<ContestParticipant>().eq(ContestParticipant::getContestId, contestId))) {
            invitedUserIds.add(cp.getUserId());
            if (Boolean.FALSE.equals(cp.getRanked())) {
                unrankedUserIds.add(cp.getUserId());
            } else {
                userIds.add(cp.getUserId());
            }
        }
        for (Record r : records) {
            userIds.add(r.getUserId());
        }
        // 班级范围参与：圈定班级的全体成员也进入榜单（支持多班）
        List<Long> classUsers = contestService.contestClassMemberUserIds(contest);
        userIds.addAll(classUsers);
        if (includeUnranked) {
            userIds.addAll(unrankedUserIds);
        } else {
            userIds.removeAll(unrankedUserIds);
        }
        userIds.removeAll(excludedUserIds);
        if (contest.isClassHomework()) userIds.retainAll(new LinkedHashSet<>(classUsers));
        if (contest.isStudentHomework()) userIds.retainAll(invitedUserIds);

        Map<Long, User> userMap = loadUserMap(userIds);
        // 校区榜（P3b）：只保留指定校区的参赛者
        if (campusFilter != null) {
            userIds.removeIf(uid -> {
                User u = userMap.get(uid);
                return u == null || !campusFilter.equals(u.getCampusId());
            });
        }
        Map<Long, Problem> problemMap = loadProblemMap(cps);
        Map<Long, Integer> problemMaxMap = loadProblemMaxMap(problemMap);        OffsetDateTime base = resolveBase(contest, records);

        // 赛后补交得分：仅非封榜快照 + 分数制赛制 + 比赛已结束 时计算
        // key = userId + "_" + problemId，value = 赛后最高 record.score（原始分，未折算）
        Map<String, Integer> afterContestBestMap = new HashMap<>();
        // key 同上，value = 该最高分对应的 record.id（供前端点开看代码）
        Map<String, Long> afterContestBestRecordMap = new HashMap<>();
        boolean computeAfter = !freezeView && SCORE_RULES.contains(rule) && endAt != null && !now.isBefore(endAt);
        if (computeAfter && !cps.isEmpty() && !userIds.isEmpty()) {
            Set<Long> problemIds = new LinkedHashSet<>();
            for (ContestProblem cp : cps) {
                problemIds.add(cp.getProblemId());
            }
            List<Record> afterRecords = recordMapper.selectList(
                    new LambdaQueryWrapper<Record>()
                            .eq(Record::getContestId, contestId)
                            .in(Record::getUserId, userIds)
                            .in(Record::getProblemId, new ArrayList<>(problemIds))
                            .eq(Record::getCanceled, false)
                            .in(Record::getStatus, new ArrayList<>(FINAL_STATUSES))
                            .gt(Record::getCreatedAt, endAt));
            for (Record r : afterRecords) {
                if (r.getUserId() == null || r.getProblemId() == null) continue;
                String key = r.getUserId() + "_" + r.getProblemId();
                int sc = r.getScore() == null ? 0 : r.getScore();
                Integer existing = afterContestBestMap.get(key);
                if (existing == null || sc > existing) {
                    afterContestBestMap.put(key, sc);
                    afterContestBestRecordMap.put(key, r.getId());
                }
            }
        }

        // 按用户分组记录
        Map<Long, Map<Long, List<Record>>> byUserProblem = new HashMap<>();
        for (Record r : records) {
            byUserProblem.computeIfAbsent(r.getUserId(), k -> new HashMap<>())
                    .computeIfAbsent(r.getProblemId(), k -> new ArrayList<>())
                    .add(r);
        }

        Set<Long> teacherIds = userRoleService.staffUserIds();
        List<Record> studentRecords = records.stream()
                .filter(record -> userIds.contains(record.getUserId()) && !teacherIds.contains(record.getUserId()))
                .toList();

        // 表头题目
        List<RankingProblemVO> header = new ArrayList<>();
        for (ContestProblem cp : cps) {
            RankingProblemVO hp = new RankingProblemVO();
            hp.setProblemId(cp.getProblemId());
            hp.setScore(cp.getScore());
            hp.setDisplayOrder(cp.getDisplayOrder());
            Problem p = problemMap.get(cp.getProblemId());
            if (p != null) {
                hp.setPid(p.getPid());
                hp.setTitle(p.getTitle());
            }
            // 一血：该题首个达到满分（AC）的人的 userId。
            // records 已按 created_at 升序（SQL 排序）且已按比赛时间区间过滤，
            // 所以遍历到第一个满分提交即为「最早 AC」。
            int maxScore = problemMaxMap.getOrDefault(cp.getProblemId(), 100);
            hp.setFirstAcUserId(findFirstAcUserId(records, cp, maxScore));
            hp.setStudentFirstAcUserId(findFirstAcUserId(studentRecords, cp, maxScore));
            header.add(hp);
        }

        // 逐用户计算
        List<RowEntry> entries = new ArrayList<>();
        for (Long uid : userIds) {
            User u = userMap.get(uid);
            RowEntry entry = new RowEntry();
            entry.userId = uid;
            entry.username = u == null ? null : u.getUsername();
            entry.realname = u == null ? null : u.getRealname();

            int solved = 0;
            int penalty = 0;
            int totalScore = 0;
            long totalTimeMinutes = 0;
            long lastSolveMillis = 0;

            for (ContestProblem cp : cps) {
                List<Record> rs = byUserProblem.getOrDefault(uid, Map.of()).get(cp.getProblemId());
                RankingCellVO cell = new RankingCellVO();
                cell.setProblemId(cp.getProblemId());
                cell.setScore(cp.getScore());
                if (rs == null || rs.isEmpty()) {
                    // 阶段191：赛内无提交、仅在比赛结束后补交了（补交分不计入总分，
                    // 只在单元格里以「0/补交分」表示，排名仍按赛内成绩）。
                    if (computeAfter && !cps.isEmpty() && !userIds.isEmpty()) {
                        Integer afterBestOnly = afterContestBestMap.get(uid + "_" + cp.getProblemId());
                        if (afterBestOnly != null && afterBestOnly > 0) {
                            int problemTotalOnly = problemMaxMap.getOrDefault(cp.getProblemId(), 100);
                            if (problemTotalOnly <= 0) problemTotalOnly = 100;
                            int baseScoreOnly = cp.getScore() == null ? 0 : cp.getScore();
                            cell.setAfterContestScore((int) Math.round((double) baseScoreOnly * afterBestOnly / problemTotalOnly));
                            // 赛内无提交、只有赛后补交：也给出记录 id，让格子可点开看代码
                            cell.setAfterContestRecordId(afterContestBestRecordMap.get(uid + "_" + cp.getProblemId()));
                        }
                    }
                    entry.cells.add(cell);
                    continue;
                }
                if (SCORE_RULES.contains(rule)) {
                    fillScoreCell(cell, cp, rs, base, rule, contest, problemMaxMap.getOrDefault(cp.getProblemId(), 100));
                    totalScore += cell.getEarnedScore() == null ? 0 : cell.getEarnedScore();
                    totalTimeMinutes += cell.getSolvedMinutes() == null ? 0 : cell.getSolvedMinutes();
                    // 赛后补交得分
                    if (computeAfter && !cps.isEmpty() && !userIds.isEmpty()) {
                        String key = uid + "_" + cp.getProblemId();
                        Integer afterBest = afterContestBestMap.get(key);
                        if (afterBest != null) {
                            int problemTotal = problemMaxMap.getOrDefault(cp.getProblemId(), 100);
                            if (problemTotal <= 0) problemTotal = 100;
                            int baseScore = cp.getScore() == null ? 0 : cp.getScore();
                            int afterEarned = (int) Math.round((double) baseScore * afterBest / problemTotal);
                            // LEDO 赛制：赛后补交不做衰减，按原始折算分比较（赛后没有比赛时间限制）
                            int earned = cell.getEarnedScore() == null ? 0 : cell.getEarnedScore();
                            if (afterEarned > earned) {
                                cell.setAfterContestScore(afterEarned);
                                cell.setAfterContestRecordId(afterContestBestRecordMap.get(key));
                            }
                        }
                    }
                } else {
                    fillAcmCell(cell, cp, rs, base);
                    if (Boolean.TRUE.equals(cell.getSolved())) {
                        solved++;
                        penalty += (cell.getSolvedMinutes() == null ? 0 : cell.getSolvedMinutes())
                                + 20 * (cell.getWrongCount() == null ? 0 : cell.getWrongCount());
                    }
                }
                entry.cells.add(cell);
            }

            if (SCORE_RULES.contains(rule)) {
                entry.totalScore = totalScore;
                entry.totalTimeMinutes = totalTimeMinutes;
            } else {
                entry.solvedCount = solved;
                entry.penalty = penalty;
                // lastSolveMillis：最后一次 AC 的时间（用于同解出数/同罚时的并列，早者靠前）
                entry.lastSolveMillis = lastSolveMillisOf(byUserProblem.getOrDefault(uid, Map.of()));
            }
            entries.add(entry);
        }

        // 排序
        Comparator<RowEntry> cmp;
        if (SCORE_RULES.contains(rule)) {
            cmp = Comparator.comparingInt((RowEntry e) -> -e.totalScore)
                    .thenComparingLong(e -> e.totalTimeMinutes)
                    .thenComparingLong(e -> e.userId);
        } else {
            cmp = Comparator.comparingInt((RowEntry e) -> -e.solvedCount)
                    .thenComparingInt(e -> e.penalty)
                    .thenComparingLong(e -> e.lastSolveMillis)
                    .thenComparingLong(e -> e.userId);
        }
        entries.sort(cmp);

        RankingVO vo = new RankingVO();
        vo.setContestId(contestId);
        vo.setCanViewAnalysis(staff || owner);
        vo.setKind(contest.getKind());
        vo.setRule(rule);
        vo.setFrozen(false);
        vo.setGeneratedAt(OffsetDateTime.now().toString());

        // OI 赛制整榜隐藏（阶段56 口径）：比赛进行中且查看者非 staff / 非 owner →
        // 不返回题目与行，前端显示「封榜中 · 比赛结束后揭晓」。
        // 与「快照式封榜」区分：这里 freezeAt 为空，前端据此渲染「整榜隐藏」而不是「封榜快照」。
        // 注：只在「已开始且未结束」区间内隐藏（未开赛时本来也没数据）。
        // 作业（homework）例外：作业强制按 OI 口径计分，但不应连带整榜隐藏——
        // 作业榜单对学生实时可见（2026-12-23 修复）；快照式封榜（lock_at）仍对作业生效。
        boolean oiRunning = contest.getBeginAt() != null && !now.isBefore(contest.getBeginAt());
        boolean oiHideWholeBoard = "OI".equals(rule) && allowFreeze && oiRunning
                && !"homework".equalsIgnoreCase(contest.getKind())
                && endAt != null && now.isBefore(endAt)
                && !staff && !owner;
        if (oiHideWholeBoard) {
            vo.setFrozen(true);
            vo.setFreezeAt(null);
            vo.setUnfreezeAt(endAt.toString());
            vo.setProblems(new ArrayList<>());
            vo.setRows(new ArrayList<>());
            return vo;
        }

        vo.setProblems(header);
        // 封榜快照：标识封榜状态 + 解封时间（= 比赛结束时间），前端据此展示提示条
        if (freezeView) {
            vo.setFrozen(true);
            vo.setFreezeAt(lockAt.toString());
            vo.setUnfreezeAt(endAt.toString());
        }

        Set<Long> realnamePeers = allowFreeze && cu != null && !entries.isEmpty()
                ? clazzGroupService.rankingRealnamePeers(cu.id()) : Set.of();
        RankingClasses rankingClasses = loadRankingClasses(userIds.stream()
                .filter(id -> !teacherIds.contains(id)).collect(Collectors.toSet()));
        Map<Long, Clazz> userClasses = rankingClasses.byUser();
        vo.setClazzOptions(rankingClasses.options());
        Map<Long, Long> rankingGroupsByUser = new HashMap<>();
        if (allowFreeze) {
            Set<Long> classIds = userClasses.values().stream().map(Clazz::getId).collect(Collectors.toSet());
            Map<Long, Map<Long, ClazzGroupService.Group>> groupsByClass = new HashMap<>();
            for (var group : clazzGroupService.rankingGroups(classIds)) {
                groupsByClass.computeIfAbsent(group.clazzId(), ignored -> new LinkedHashMap<>())
                        .putIfAbsent(group.group().id(), group.group());
                Clazz userClass = group.userId() == null ? null : userClasses.get(group.userId());
                if (userClass != null && userClass.getId().equals(group.clazzId())) {
                    rankingGroupsByUser.put(group.userId(), group.group().id());
                }
            }
            Map<Long, List<ClazzGroupService.Group>> groupOptions = new HashMap<>();
            groupsByClass.forEach((classId, groups) -> groupOptions.put(classId, List.copyOf(groups.values())));
            vo.setClazzGroups(groupOptions);
        }
        int rank = 0;
        for (RowEntry e : entries) {
            RankingRowVO row = new RankingRowVO();
            row.setRank(unrankedUserIds.contains(e.userId) ? null : ++rank);
            row.setUserId(e.userId);
            row.setTeacher(teacherIds.contains(e.userId));
            row.setUsername(e.username);
            row.setRealname(realnamePeers.contains(e.userId)
                    ? e.realname : realnameMasker.mask(e.realname, e.userId, cu));
            User rowUser = userMap.get(e.userId);
            if (rowUser != null) {
                row.setCultureClass(rowUser.getCultureClass());
            }
            Clazz userClass = userClasses.get(e.userId);
            if (userClass != null) {
                row.setClazzId(userClass.getId());
                row.setClazzName(userClass.getName());
                row.setGroupId(rankingGroupsByUser.get(e.userId));
            }
            row.setSolvedCount(e.solvedCount);
            row.setPenalty(e.penalty);
            row.setTotalScore(e.totalScore);
            row.setCells(e.cells);
            vo.getRows().add(row);
        }
        return vo;
    }

    // ------------------------------------------------------------------
    // 单题填充
    // ------------------------------------------------------------------

    private void fillAcmCell(RankingCellVO cell, ContestProblem cp, List<Record> rs, OffsetDateTime base) {
        int firstAc = -1;
        for (int i = 0; i < rs.size(); i++) {
            if ("AC".equals(rs.get(i).getStatus())) {
                firstAc = i;
                break;
            }
        }
        if (firstAc < 0) {
            cell.setSolved(false);
            cell.setAttempts(rs.size());
            Record last = rs.get(rs.size() - 1);
            cell.setStatus(last.getStatus());
            cell.setLastSubmitId(last.getId());
            cell.setLastSubmitAt(last.getCreatedAt());
            cell.setLastSubmitMinutes(minutesSince(base, last.getCreatedAt()));
            return;
        }
        int wrong = 0;
        for (int i = 0; i < firstAc; i++) {
            String s = rs.get(i).getStatus();
            if (s != null && PENALTY_STATUSES.contains(s)) {
                wrong++;
            }
        }
        cell.setSolved(true);
        cell.setAttempts(firstAc + 1);
        cell.setWrongCount(wrong);
        cell.setSolvedMinutes(minutesSince(base, rs.get(firstAc).getCreatedAt()));
        cell.setStatus("AC");
        cell.setLastAcId(rs.get(firstAc).getId());
        cell.setLastAcMinutes(cell.getSolvedMinutes());
        Record lastRec = rs.get(rs.size() - 1);
        cell.setLastSubmitId(lastRec.getId());
        cell.setLastSubmitAt(lastRec.getCreatedAt());
        cell.setLastSubmitMinutes(minutesSince(base, lastRec.getCreatedAt()));
    }

    /**
     * 按总分规则填充单题单元格（OI / IOI / LEDO 共用）：取该选手在该题所有提交中的最高分，
     * 再按「比赛内该题分值 / 题目满分」折算到比赛分值，得到该题得分。
     *
     * <p>按测试点给分（阶段62）后，{@code record.score} 为「Σ 通过的测试点分数」，
     * 满分 = {@code problem.total_score}（默认 100）。本题得分 =
     * {@code round(contest_problem.score × record.score / problemTotal)}；
     * 当两者均为默认 100 时退化为「直接取 record.score」，即各题得分之和。</p>
     *
     * <p><b>子任务（阶段66）</b>：{@code problemTotal} 由调用方按「题目有效满分」传入——
     * 配置了子任务时取 Σ 各子任务满分（见 {@code loadProblemMaxMap}），否则为
     * {@code problem.total_score}（默认 100）。</p>
     *
     * <p>LEDO 额外按“最高分那次提交”的时间做线性衰减（越早越高，最低约为基础分一半）。</p>
     */
    /**
     * 找出某题「第一个 AC（满分）」的人的 userId（一血）。
     *
     * <p>records 已由 SQL 按 created_at 升序且已按比赛时间区间过滤，
     * 因此按时间遍历，第一个得分达到满分的提交者就是最早 AC 的人。
     * 与 fillScoreCell 的满分口径一致（{@code score >= problemTotal}）。</p>
     *
     * @return 首个满分提交者 userId；无人满分返回 null
     */
    private Long findFirstAcUserId(List<Record> records, ContestProblem cp, int problemTotal) {
        if (records == null || records.isEmpty()) {
            return null;
        }
        int total = problemTotal <= 0 ? 100 : problemTotal;
        for (Record r : records) {
            if (r.getProblemId() == null || !r.getProblemId().equals(cp.getProblemId())) {
                continue;
            }
            if (r.getUserId() == null) {
                continue;
            }
            int sc = r.getScore() == null ? 0 : r.getScore();
            if (sc >= total) {
                return r.getUserId();
            }
        }
        return null;
    }

    private void fillScoreCell(RankingCellVO cell, ContestProblem cp, List<Record> rs,
                               OffsetDateTime base, String rule, Contest contest, int problemTotal) {
        int best = -1;
        Record bestRecord = null;
        for (Record r : rs) {
            int sc = r.getScore() == null ? 0 : r.getScore();
            if (sc > best) {
                best = sc;
                bestRecord = r;
            }
        }
        if (bestRecord == null) {
            return;
        }
        if (problemTotal <= 0) {
            problemTotal = 100;
        }
        int baseScore = cp.getScore() == null ? 0 : cp.getScore();
        // 按题目总分折算到比赛分值（默认均 100 时等于 best，即「各题得分之和」）
        int earned = (int) Math.round((double) baseScore * best / problemTotal);
        if ("LEDO".equals(rule)) {
            earned = applyLedoDecay(earned, contest, bestRecord.getCreatedAt());
        }
        cell.setEarnedScore(earned);
        cell.setSolved(best > 0 && best >= problemTotal);
        cell.setAttempts(rs.size());
        cell.setStatus(bestRecord.getStatus());
        cell.setSolvedMinutes(minutesSince(base, bestRecord.getCreatedAt()));
        // AC（满分）时才给 lastAcId；无论是否 AC 都给最后一次提交
        if (Boolean.TRUE.equals(cell.getSolved())) {
            cell.setLastAcId(bestRecord.getId());
            cell.setLastAcMinutes(cell.getSolvedMinutes());
        }
        Record lastRec = rs.get(rs.size() - 1);
        cell.setLastSubmitId(lastRec.getId());
        cell.setLastSubmitAt(lastRec.getCreatedAt());
        cell.setLastSubmitMinutes(minutesSince(base, lastRec.getCreatedAt()));
    }

    /**
     * 乐多（CF）衰减：得分 = 基础分 × (1 − 0.5 × 已过时间占比)，
     * 已过时间占比 = 该次最高分提交相对比赛时长（beginAt→endAt）的比例，钳制到 [0,1]。
     */
    private static int applyLedoDecay(int baseEarned, Contest contest, OffsetDateTime submitAt) {
        if (submitAt == null || contest.getBeginAt() == null || contest.getEndAt() == null) {
            return baseEarned;
        }
        long total = Duration.between(contest.getBeginAt(), contest.getEndAt()).getSeconds();
        if (total <= 0) {
            return baseEarned;
        }
        double ratio = (double) Duration.between(contest.getBeginAt(), submitAt).getSeconds() / total;
        if (ratio < 0) {
            ratio = 0;
        }
        if (ratio > 1) {
            ratio = 1;
        }
        return (int) Math.round(baseEarned * (1.0 - 0.5 * ratio));
    }

    // ------------------------------------------------------------------
    // 内部辅助
    // ------------------------------------------------------------------

    private static int minutesSince(OffsetDateTime base, OffsetDateTime t) {
        if (t == null) {
            return 0;
        }
        long seconds = Duration.between(base, t).getSeconds();
        if (seconds < 0) {
            seconds = 0;
        }
        return (int) (seconds / 60);
    }

    private static OffsetDateTime resolveBase(Contest contest, List<Record> records) {
        if (contest.getBeginAt() != null) {
            return contest.getBeginAt();
        }
        if (contest.getCreatedAt() != null) {
            return contest.getCreatedAt();
        }
        if (!records.isEmpty()) {
            return records.get(0).getCreatedAt();
        }
        return OffsetDateTime.now();
    }

    private static long lastSolveMillisOf(Map<Long, List<Record>> byProblem) {
        long max = 0;
        for (List<Record> rs : byProblem.values()) {
            for (Record r : rs) {
                if ("AC".equals(r.getStatus()) && r.getCreatedAt() != null) {
                    max = Math.max(max, r.getCreatedAt().toInstant().toEpochMilli());
                }
            }
        }
        return max;
    }

    private record RankingClasses(Map<Long, Clazz> byUser, List<RankingVO.ClassOption> options) {}

    /** 多班所属者沿用原有归班规则，筛选框独立按展示顺序排序。 */
    private RankingClasses loadRankingClasses(Set<Long> userIds) {
        if (userIds.isEmpty()) {
            return new RankingClasses(Map.of(), List.of());
        }
        List<ClazzMember> members = clazzMemberMapper.selectList(
                new LambdaQueryWrapper<ClazzMember>()
                        .in(ClazzMember::getUserId, new ArrayList<>(userIds))
                        .orderByAsc(ClazzMember::getClazzId));
        Set<Long> clazzIds = new LinkedHashSet<>();
        for (ClazzMember m : members) {
            clazzIds.add(m.getClazzId());
        }
        Map<Long, Clazz> clazzById = new HashMap<>();
        List<Clazz> orderedClasses = clazzMapper.selectInDisplayOrder(clazzIds);
        for (Clazz clazz : orderedClasses) {
            clazzById.put(clazz.getId(), clazz);
        }
        Map<Long, Clazz> result = new HashMap<>();
        for (ClazzMember member : members) {
            Clazz clazz = clazzById.get(member.getClazzId());
            if (clazz != null) {
                result.putIfAbsent(member.getUserId(), clazz);
            }
        }
        Set<Long> displayed = result.values().stream().map(Clazz::getId).collect(Collectors.toSet());
        var options = orderedClasses.stream()
                .filter(clazz -> displayed.contains(clazz.getId()) && clazz.getName() != null)
                .map(clazz -> new RankingVO.ClassOption(clazz.getId(), clazz.getName()))
                .toList();
        return new RankingClasses(result, options);
    }

    private Map<Long, User> loadUserMap(Set<Long> userIds) {
        if (userIds.isEmpty()) {
            return Map.of();
        }
        Map<Long, User> map = new HashMap<>();
        for (User u : userMapper.selectBatchIds(new ArrayList<>(userIds))) {
            map.put(u.getId(), u);
        }
        return map;
    }

    private Map<Long, Problem> loadProblemMap(List<ContestProblem> cps) {
        if (cps.isEmpty()) {
            return Map.of();
        }
        Set<Long> ids = new LinkedHashSet<>();
        for (ContestProblem cp : cps) {
            ids.add(cp.getProblemId());
        }
        Map<Long, Problem> map = new HashMap<>();
        for (Problem p : problemMapper.selectBatchIds(new ArrayList<>(ids))) {
            map.put(p.getId(), p);
        }
        return map;
    }

    /**
     * 计算每题「有效满分」（阶段66）：
     * 配置了子任务时取 Σ 各子任务满分（&gt;0 时）；否则为 {@code problem.total_score}（默认 100）。
     * 用于 OI/IOI/LEDO 把 {@code record.score} 折算到比赛分值，以及判定是否满分。
     */
    private Map<Long, Integer> loadProblemMaxMap(Map<Long, Problem> problemMap) {
        Map<Long, Integer> out = new HashMap<>();
        if (problemMap.isEmpty()) {
            return out;
        }
        // 各题最新版本的测试数据行（version 降序 → putIfAbsent 保留最新）
        List<ProblemData> datas = problemDataMapper.selectList(
                new LambdaQueryWrapper<ProblemData>()
                        .in(ProblemData::getProblemId, problemMap.keySet())
                        .orderByDesc(ProblemData::getVersion));
        Map<Long, String> subtaskCfg = new HashMap<>();
        for (ProblemData d : datas) {
            subtaskCfg.putIfAbsent(d.getProblemId(), d.getSubtaskConfig());
        }
        for (Map.Entry<Long, Problem> e : problemMap.entrySet()) {
            Problem p = e.getValue();
            int def = (p == null || p.getTotalScore() == null || p.getTotalScore() <= 0)
                    ? 100 : p.getTotalScore();
            int max = def;
            String json = subtaskCfg.get(e.getKey());
            if (json != null && !json.isBlank()) {
                int sum = 0;
                for (SubtaskConfig s : SubtaskSupport.parseConfig(json)) {
                    sum += Math.max(0, s.getScore());
                }
                if (sum > 0) {
                    max = sum;
                }
            }
            out.put(e.getKey(), max);
        }
        return out;
    }

    /** 排序用中间结构。 */
    private static final class RowEntry {
        Long userId;
        String username;
        String realname;
        int solvedCount;
        int penalty;
        int totalScore;
        long totalTimeMinutes;
        long lastSolveMillis;
        final List<RankingCellVO> cells = new ArrayList<>();
    }
}
