package com.ojtime.web.contest;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.ojtime.web.clazz.CampusScope;
import com.ojtime.web.audit.Audit;
import com.ojtime.web.audit.AuditContext;
import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.auth.perm.RealnameMasker;
import com.ojtime.web.badge.BadgeService;
import com.ojtime.web.clazz.entity.Clazz;
import com.ojtime.web.clazz.entity.ClazzMember;
import com.ojtime.web.clazz.mapper.ClazzMapper;
import com.ojtime.web.clazz.mapper.ClazzMemberMapper;
import com.ojtime.web.common.ResourceNotFoundException;
import com.ojtime.web.limit.ContentLimitService;
import com.ojtime.web.limit.LimitSettings;
import com.ojtime.web.contest.dto.AddParticipantsRequest;
import com.ojtime.web.contest.dto.ContestCreateRequest;
import com.ojtime.web.contest.dto.ContestBannerVO;
import com.ojtime.web.contest.dto.ContestDetailVO;
import com.ojtime.web.contest.dto.ContestListItemVO;
import com.ojtime.web.contest.dto.ContestPageVO;
import com.ojtime.web.contest.dto.ContestProblemVO;
import com.ojtime.web.contest.dto.ContestUpdateRequest;
import com.ojtime.web.contest.dto.ParticipantVO;
import com.ojtime.web.contest.entity.Contest;
import com.ojtime.web.contest.entity.ContestClazz;
import com.ojtime.web.contest.entity.ContestExcludedUser;
import com.ojtime.web.contest.entity.ContestParticipant;
import com.ojtime.web.contest.entity.ContestProblem;
import com.ojtime.web.contest.mapper.ContestClazzMapper;
import com.ojtime.web.contest.mapper.ContestExcludedUserMapper;
import com.ojtime.web.contest.mapper.ContestMapper;
import com.ojtime.web.contest.mapper.ContestParticipantMapper;
import com.ojtime.web.contest.mapper.ContestProblemMapper;
import com.ojtime.web.problem.entity.Problem;
import com.ojtime.web.problem.mapper.ProblemMapper;
import com.ojtime.web.problem.ProblemDataStorageService;
import com.ojtime.web.record.entity.Record;
import com.ojtime.web.record.entity.User;
import com.ojtime.web.record.mapper.RecordMapper;
import com.ojtime.web.record.mapper.UserMapper;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 比赛/作业服务：列表、详情、CRUD、报名/参与、提交归属校验。
 *
 * <p>权限规则（阶段 7）：</p>
 * <ul>
 *   <li>列表/详情：公开赛人人可见；私有赛仅参与者、教师/管理员可见。</li>
 *   <li>创建：教师/管理员。</li>
 *   <li>更新/删除/添加参与者：管理员任意；教师仅能操作自己创建的赛（owner 规则）。</li>
 *   <li>报名：学生可对 allow_register=true 的赛自主报名（未结束前）。</li>
 *   <li>提交：学生须为参与者（公开赛自动参与）且在比赛时间窗内；教师/管理员放宽。</li>
 * </ul>
 */
@Service
public class ContestService {

    private final ContestMapper contestMapper;
    private final ContestProblemMapper contestProblemMapper;
    private final ContestParticipantMapper participantMapper;
    private final ContestExcludedUserMapper excludedUserMapper;
    private final ProblemMapper problemMapper;
    private final ProblemDataStorageService problemData;
    private final UserMapper userMapper;
    private final RecordMapper recordMapper;
    private final ClazzMapper clazzMapper;
    private final ClazzMemberMapper clazzMemberMapper;
    private final ContestClazzMapper contestClazzMapper;
    private final BadgeService badgeService;
    private final ContestValidator contestValidator;
    private final CampusScope campusScope;

    private final RealnameMasker realnameMasker;

    public ContestService(
                      RealnameMasker realnameMasker,
                  ContestMapper contestMapper,
                          ContestProblemMapper contestProblemMapper,
                          ContestParticipantMapper participantMapper,
                          ContestExcludedUserMapper excludedUserMapper,
                          ProblemMapper problemMapper,
                          ProblemDataStorageService problemData,
                          UserMapper userMapper,
                          RecordMapper recordMapper,
                          ClazzMapper clazzMapper,
                          ClazzMemberMapper clazzMemberMapper,
                          ContestClazzMapper contestClazzMapper,
                          BadgeService badgeService,
                          ContestValidator contestValidator,
                          CampusScope campusScope) {

        this.realnameMasker = realnameMasker;
        this.contestMapper = contestMapper;
        this.contestProblemMapper = contestProblemMapper;
        this.participantMapper = participantMapper;
        this.excludedUserMapper = excludedUserMapper;
        this.problemMapper = problemMapper;
        this.problemData = problemData;
        this.userMapper = userMapper;
        this.recordMapper = recordMapper;
        this.clazzMapper = clazzMapper;
        this.clazzMemberMapper = clazzMemberMapper;
        this.contestClazzMapper = contestClazzMapper;
        this.badgeService = badgeService;
        this.contestValidator = contestValidator;
        this.campusScope = campusScope;
    }

    // ------------------------------------------------------------------
    // 列表
    // ------------------------------------------------------------------

    public ContestPageVO list(long page, long size, String kind, String status, String keyword) {
        long p = Math.max(1, page);
        long s = Math.min(Math.max(1, size), 100);

        LambdaQueryWrapper<Contest> qw = new LambdaQueryWrapper<>();
        qw.eq(Contest::getDeleted, false);
        if (kind != null && !kind.isBlank()) {
            qw.eq(Contest::getKind, ContestSupport.normalizeKind(kind));
        }
        if (keyword != null && !keyword.isBlank()) {
            qw.apply("lower(title) LIKE lower({0})", "%" + keyword.trim() + "%");
        }

        applyVisibilityFilter(qw, AuthUtils.currentUser());
        qw.orderByDesc(Contest::getCreatedAt);
        Page<Contest> result = contestMapper.selectPage(new Page<>(p, s), qw);

        ContestPageVO vo = new ContestPageVO();
        vo.setTotal(result.getTotal());
        vo.setPage(result.getCurrent());
        vo.setSize(result.getSize());

        for (Contest c : result.getRecords()) {
            ContestListItemVO item = new ContestListItemVO();
            item.setId(c.getId());
            item.setTitle(c.getTitle());
            item.setKind(c.getKind());
            item.setHomeworkAudience(c.getHomeworkAudience());
            item.setRule(c.getRule());
            item.setBeginAt(c.getBeginAt());
            item.setEndAt(c.getEndAt());
            item.setIsPublic(c.getIsPublic());
            item.setAllowRegister(c.getAllowRegister());
            item.setClazzId(c.getClazzId());
            List<Long> cids = clazzIdsOf(c.getId(), c.getClazzId());
            item.setClazzIds(cids);
            item.setStatus(ContestSupport.computeStatus(c));
            item.setProblemCount(countProblems(c.getId()));
            item.setParticipantCount(countParticipants(c));
            item.setBannerUrl(c.getBannerUrl());
            item.setCampusId(c.getCampusId());
            item.setOwnerId(c.getOwnerId());
            vo.getItems().add(item);
        }
        return vo;
    }

    /**
     * 叠加「可见范围」过滤条件：教职工（contest.view.staff）不加限制；学生/游客
     * 只看公开比赛、已参与（报名/指定）的比赛、以及所属班级圈定的比赛/作业。
     * 列表（{@link #list}）与横幅轮播（{@link #listBanners}）共用同一口径。
     */
    /** 校验可见范围四档；非法值回退默认值（多校区改造 P3b）。 */
    private static String normalizeAudience(String raw, String def) {
        if (raw == null || raw.isBlank()) {
            return def;
        }
        String v = raw.trim().toLowerCase();
        if (!v.equals("clazz") && !v.equals("campus") && !v.equals("school") && !v.equals("public")) {
            throw new IllegalArgumentException("audience 只能是 clazz / campus / school / public");
        }
        return v;
    }

    private static void requireCampusAudiencePlacement(Contest contest) {
        if ("campus".equals(contest.getAudience()) && contest.getCampusId() == null) {
            throw new IllegalArgumentException("本校区比赛必须有归属校区");
        }
    }

    private void applyVisibilityFilter(LambdaQueryWrapper<Contest> qw, CurrentUser cu) {
        boolean privileged = PermissionService.viewStaff(cu, PermKeys.CONTEST_VIEW_STAFF);
        // 校区（多校区改造 P3）：校区级教师只看本校区（或自己创建的）；校级（contest.view.school）看全部
        if (privileged && !campusScope.canCross(cu, PermKeys.CONTEST_VIEW_SCHOOL)) {
            Long own = campusScope.campusIdOf(cu);
            qw.and(w -> {
                w.eq(Contest::getOwnerId, cu.id());
                if (own != null) w.or().eq(Contest::getCampusId, own);
            });
        }
        if (!privileged) {
            // 学生/匿名：只看公开赛、已参与（报名/指定）的赛、或所属班级圈定的赛
            List<Long> joinedContestIds = cu == null ? List.of()
                    : contestIdsOfParticipant(cu.id());
            List<Long> myClazzIds = cu == null ? List.of()
                    : clazzMemberMapper.selectList(new LambdaQueryWrapper<ClazzMember>()
                            .eq(ClazzMember::getUserId, cu.id()))
                            .stream().map(ClazzMember::getClazzId).toList();
            Long myCampusId = cu == null ? null : campusScope.campusIdOf(cu);
            qw.and(w -> {
                w.nested(publicContest -> publicContest.eq(Contest::getAudience, "public").eq(Contest::getIsPublic, true));
                // 多校区改造 R5：audience 四档对学生生效
                //   public = 公开（含游客，等同 is_public）
                //   school = 全校（登录学生可见，不分校区）
                //   campus = 本校区（学生所属校区可见）
                //   clazz  = 班级作业（走下方既有班级圈定逻辑）
                if (cu != null) {
                    w.or(a -> a.eq(Contest::getAudience, "school"));
                }
                if (myCampusId != null) {
                    w.or(a -> a.eq(Contest::getAudience, "campus").eq(Contest::getCampusId, myCampusId));
                }
                if (!joinedContestIds.isEmpty()) {
                    w.or(joined -> joined.eq(Contest::getAudience, "clazz").in(Contest::getId, joinedContestIds)
                            .and(audience -> audience.isNull(Contest::getHomeworkAudience)
                                    .or().ne(Contest::getHomeworkAudience, Contest.HOMEWORK_BY_CLASS)));
                }
                if (!myClazzIds.isEmpty()) {
                    List<ContestClazz> classLinks = contestClazzMapper.selectList(
                            new LambdaQueryWrapper<ContestClazz>().in(ContestClazz::getClazzId, myClazzIds));
                    List<Long> legacyContestIds = classLinks.stream().map(ContestClazz::getContestId).distinct().toList();
                    w.or(legacy -> legacy.eq(Contest::getAudience, "clazz").isNull(Contest::getHomeworkAudience).and(classes -> {
                        classes.in(Contest::getClazzId, myClazzIds);
                        if (!legacyContestIds.isEmpty()) classes.or().in(Contest::getId, legacyContestIds);
                    }));
                    Set<Long> activeClassIds = clazzMapper.selectBatchIds(myClazzIds).stream()
                            .filter(c -> !Boolean.TRUE.equals(c.getDeleted())).map(Clazz::getId)
                            .collect(java.util.stream.Collectors.toSet());
                    List<Long> classHomeworkIds = classLinks.stream()
                            .filter(link -> activeClassIds.contains(link.getClazzId()))
                            .map(ContestClazz::getContestId).distinct().toList();
                    if (!classHomeworkIds.isEmpty()) {
                        w.or(homework -> homework.eq(Contest::getAudience, "clazz").eq(Contest::getHomeworkAudience, Contest.HOMEWORK_BY_CLASS)
                                .in(Contest::getId, classHomeworkIds));
                    }
                }
            });
        }
    }

    // ------------------------------------------------------------------
    // 横幅轮播（比赛列表页顶部 / 首页轮播）
    // ------------------------------------------------------------------

    /**
     * 未开始 + 进行中的比赛（最多 10 条，按可见范围过滤），进行中排前面，其余按 beginAt 升序。
     *
     * <p>公开接口，游客可访问，可见范围与 {@link #list} 一致（见
     * {@link #applyVisibilityFilter}）：公开比赛人人可见；非公开比赛仅范围内成员
     * （所属班级、已报名/指定参与者、教职工）可见；游客只看公开比赛。
     * 只看 deleted=false 且 kind=contest（作业不参与比赛横幅）。</p>
     */
    public List<ContestBannerVO> listBanners() {
        OffsetDateTime now = OffsetDateTime.now();
        LambdaQueryWrapper<Contest> qw = new LambdaQueryWrapper<>();
        qw.eq(Contest::getDeleted, false)
                .eq(Contest::getKind, "contest")
                .isNotNull(Contest::getBeginAt)
                .isNotNull(Contest::getEndAt)
                .and(w -> w.isNull(Contest::getEndAt).or().ge(Contest::getEndAt, now));

        applyVisibilityFilter(qw, AuthUtils.currentUser());
        qw.orderByAsc(Contest::getBeginAt).last("LIMIT 10");

        List<Contest> contests = contestMapper.selectList(qw);
        List<ContestBannerVO> running = new ArrayList<>();
        List<ContestBannerVO> upcoming = new ArrayList<>();
        for (Contest c : contests) {
            String status = ContestSupport.computeStatus(c);
            if ("ended".equals(status)) {
                continue;
            }
            ContestBannerVO vo = new ContestBannerVO();
            vo.setId(c.getId());
            vo.setTitle(c.getTitle());
            vo.setBeginAt(c.getBeginAt());
            vo.setEndAt(c.getEndAt());
            vo.setStatus(status);
            vo.setBannerUrl(c.getBannerUrl());
            vo.setHomeBannerUrl(c.getHomeBannerUrl());
            vo.setRule(c.getRule());
            vo.setProblemCount(countProblems(c.getId()));
            if ("running".equals(status)) {
                running.add(vo);
            } else {
                upcoming.add(vo);
            }
        }
        List<ContestBannerVO> result = new ArrayList<>(running);
        result.addAll(upcoming);
        return result.size() > 10 ? result.subList(0, 10) : result;
    }

    // ------------------------------------------------------------------
    // 详情
    // ------------------------------------------------------------------

    /** 取比赛/作业类型（contest / homework）；不存在抛 404。 */
    public String kindOf(Long id) {
        return contestValidator.requireContest(id).getKind();
    }

    public ContestDetailVO getDetail(Long id) {
        Contest contest = requireVisible(id);
        CurrentUser cu = AuthUtils.currentUser();
        boolean privileged = PermissionService.viewStaff(cu, PermKeys.CONTEST_VIEW_STAFF);
        boolean participant = cu != null && contestValidator.isEligible(contest, cu.id());
        boolean started = contest.getBeginAt() == null || !OffsetDateTime.now().isBefore(contest.getBeginAt());
        boolean contentVisible = privileged
                || Boolean.TRUE.equals(contest.getProblemPublic())
                || (participant && started);

        ContestDetailVO vo = new ContestDetailVO();
        vo.setId(contest.getId());
        vo.setTitle(contest.getTitle());
        vo.setContent(contest.getContent());
        vo.setKind(contest.getKind());
        vo.setRule(contest.getRule());
        vo.setBeginAt(contest.getBeginAt());
        vo.setEndAt(contest.getEndAt());
        vo.setLockAt(contest.getLockAt());
        vo.setIsPublic(contest.getIsPublic());
        vo.setAudience(contest.getAudience());
        vo.setAllowRegister(contest.getAllowRegister());
        vo.setProblemPublic(contest.getProblemPublic());
        vo.setHideProblems(contest.getHideProblems());
        // 阶段191：缺省视为允许（与列默认 true 一致）
        vo.setAllowLateSubmit(contest.getAllowLateSubmit() == null || contest.getAllowLateSubmit());
        vo.setArenaEnabled(!"homework".equals(contest.getKind()) && Boolean.TRUE.equals(contest.getArenaEnabled()));
        vo.setStudioEnabled(Boolean.TRUE.equals(contest.getStudioEnabled()));
        vo.setScreenSwitchMonitor(Boolean.TRUE.equals(contest.getScreenSwitchMonitor()));
        vo.setScreenSwitchLimit(contest.getScreenSwitchLimit() == null ? 3 : contest.getScreenSwitchLimit());
        vo.setAllowCopyPaste(contest.getAllowCopyPaste() == null || Boolean.TRUE.equals(contest.getAllowCopyPaste()));
        vo.setAllowedLanguages(contest.getAllowedLanguages());
        vo.setShowRanking(contest.getShowRanking() == null || Boolean.TRUE.equals(contest.getShowRanking()));
        vo.setServerTime(OffsetDateTime.now());
        vo.setClazzId(contest.getClazzId());
        vo.setClazzName(clazzNameOf(contest.getClazzId()));
        List<Clazz> detailClasses = clazzMapper.selectInDisplayOrder(clazzIdsOf(contest.getId(), contest.getClazzId()));
        vo.setClazzIds(detailClasses.stream().map(Clazz::getId).toList());
        vo.setClazzNames(detailClasses.stream().map(Clazz::getName).toList());
        vo.setLadderEnabled(contest.getLadderEnabled());
        vo.setBannerUrl(contest.getBannerUrl());
        vo.setHomeBannerUrl(contest.getHomeBannerUrl());
        vo.setOwnerId(contest.getOwnerId());
        vo.setCampusId(contest.getCampusId());
        vo.setStatus(ContestSupport.computeStatus(contest));
        vo.setParticipantCount(countParticipants(contest));
        vo.setHomeworkAudience(contest.getHomeworkAudience());
        vo.setParticipated(participant);
        boolean rankingOpen = privileged || (participant && (!"running".equals(vo.getStatus()) || !Boolean.FALSE.equals(contest.getShowRanking())));
        vo.setCanViewRanking(rankingOpen);

        User owner = contest.getOwnerId() == null ? null : userMapper.selectById(contest.getOwnerId());
        vo.setOwnerUsername(owner == null ? null : owner.getUsername());

        List<ContestProblem> cps = contestProblemMapper.selectList(
                new LambdaQueryWrapper<ContestProblem>()
                        .eq(ContestProblem::getContestId, id)
                        .orderByAsc(ContestProblem::getDisplayOrder));
        Map<Long, Problem> problemMap = loadProblemMap(cps);
        for (ContestProblem cp : cps) {
            ContestProblemVO pvo = new ContestProblemVO();
            pvo.setProblemId(cp.getProblemId());
            pvo.setScore(cp.getScore());
            pvo.setDisplayOrder(cp.getDisplayOrder());
            Problem pr = problemMap.get(cp.getProblemId());
            if (pr != null) {
                pvo.setPid(pr.getPid());
                pvo.setTitle(pr.getTitle());
            }
            pvo.setContentVisible(contentVisible);
            if (contentVisible && pr != null) {
                pvo.setContent(pr.getContent());
            }
            vo.getProblems().add(pvo);
        }
        return vo;
    }

    // ------------------------------------------------------------------
    // 写操作
    // ------------------------------------------------------------------

    @Audit(action = "contest.create", targetType = "contest")
    @Transactional
    public ContestDetailVO create(ContestCreateRequest req) {
        CurrentUser cu = PermissionService.require(PermKeys.CONTEST_CREATE, "仅教师或管理员可执行该操作");

        String title = ContestSupport.trim(req.getTitle());
        if (title.isEmpty()) {
            throw new IllegalArgumentException("title 不能为空");
        }
        ContentLimitService.check(LimitSettings.CONTEST_TITLE, title);
        String kind = ContestSupport.normalizeKind(req.getKind());
        String rule = ContestSupport.normalizeRule(req.getRule());
        boolean homework = "homework".equals(kind);
        List<Long> classIds = resolveClazzIds(cu, req.getClazzId(), req.getClazzIds());
        List<Long> students = validateNewHomeworkAudience(cu, homework, req.getHomeworkAudience(), classIds, req.getParticipantIds());

        Contest contest = new Contest();
        contest.setTitle(title);
        contest.setContent(ContestSupport.trim(req.getContent()));
        contest.setKind(kind);
        contest.setRule(rule);
        contest.setBeginAt(req.getBeginAt());
        contest.setEndAt(req.getEndAt());
        contest.setLockAt(ContestSupport.resolveLockAt(req.getFreezeEnabled(), req.getLockAt(),
                req.getLockMinutesBeforeEnd(), req.getEndAt()));
        contest.setHomeworkAudience(homework ? homeworkAudience(req.getHomeworkAudience()) : null);
        contest.setIsPublic(!homework && !Boolean.FALSE.equals(req.getIsPublic()));
        contest.setAllowRegister(!homework && Boolean.TRUE.equals(req.getAllowRegister()));
        contest.setProblemPublic(Boolean.TRUE.equals(req.getProblemPublic()));
        contest.setHideProblems(req.getHideProblems() == null || req.getHideProblems());
        contest.setAllowLateSubmit(req.getAllowLateSubmit() == null || req.getAllowLateSubmit());
        boolean arena = !homework && Boolean.TRUE.equals(req.getArenaEnabled());
        contest.setArenaEnabled(arena);
        if (arena) {
            contest.setStudioEnabled(Boolean.TRUE.equals(req.getStudioEnabled()));
            contest.setScreenSwitchMonitor(Boolean.TRUE.equals(req.getScreenSwitchMonitor()));
            int ssl = req.getScreenSwitchLimit() == null ? 3 : Math.max(0, Math.min(100, req.getScreenSwitchLimit()));
            contest.setScreenSwitchLimit(ssl);
            contest.setAllowCopyPaste(req.getAllowCopyPaste() == null || Boolean.TRUE.equals(req.getAllowCopyPaste()));
            contest.setAllowedLanguages(normalizeAllowedLanguages(req.getAllowedLanguages()));
        } else {
            contest.setStudioEnabled(false);
            contest.setScreenSwitchMonitor(false);
            contest.setScreenSwitchLimit(3);
            contest.setAllowCopyPaste(true);
            contest.setAllowedLanguages(null);
        }
        contest.setShowRanking(req.getShowRanking() == null || Boolean.TRUE.equals(req.getShowRanking()));
        contest.setClazzId(homework ? null : req.getClazzId());
        // 天梯：缺省计入；显式 false 才排除；作业（homework）恒不计入天梯
        contest.setLadderEnabled(!!"contest".equals(kind) && !Boolean.FALSE.equals(req.getLadderEnabled()));
        contest.setBannerUrl(ContestSupport.normalizeBannerUrl(req.getBannerUrl()));
        contest.setHomeBannerUrl(ContestSupport.normalizeBannerUrl(req.getHomeBannerUrl()));
        contest.setOwnerId(cu.id());
        contest.setCampusId(campusScope.campusIdOf(cu));
        // 可见范围四档（P3）：作业=按班；比赛按 isPublic 分公开 / 全校
        contest.setAudience(homework ? "clazz" : normalizeAudience(req.getAudience(),
                Boolean.TRUE.equals(contest.getIsPublic()) ? "public" : "school"));
        contest.setIsPublic("public".equals(contest.getAudience()));
        requireCampusAudiencePlacement(contest);
        contest.setDeleted(false);
        contestMapper.insert(contest);
        saveContestClazz(contest.getId(), classIds);
        students.forEach(uid -> addParticipantQuietly(contest.getId(), uid));

        replaceProblems(contest.getId(), req.getProblems());
        return getDetail(contest.getId());
    }

    @Audit(action = "contest.update", targetType = "contest", idArg = 0)
    @Transactional
    public ContestDetailVO update(Long id, ContestUpdateRequest req) {
        CurrentUser cu = PermissionService.require(PermKeys.CONTEST_EDIT_OWN, "仅教师或管理员可执行该操作");
        Contest contest = requireContestForUpdate(id);
        contestValidator.assertCanWrite(contest, cu);
        AuditContext.before(contest);

        if (req.getTitle() != null && !req.getTitle().isBlank()) {
            contest.setTitle(ContestSupport.trim(req.getTitle()));
        }
        if (req.getAudience() != null) {
            contest.setAudience(normalizeAudience(req.getAudience(), contest.getAudience()));
        }
        if (req.getContent() != null) {
            contest.setContent(ContestSupport.trim(req.getContent()));
        }
        ContentLimitService.check(LimitSettings.CONTEST_TITLE, contest.getTitle());
        String originalKind = contest.getKind();
        String kind = req.getKind() == null || req.getKind().isBlank()
                ? originalKind : ContestSupport.normalizeKind(req.getKind());
        boolean converting = "homework".equals(kind) && !"homework".equals(originalKind);
        boolean scoped = contest.getHomeworkAudience() != null;
        if (scoped && (!"homework".equals(kind) || (req.getHomeworkAudience() != null
                && !contest.getHomeworkAudience().equals(homeworkAudience(req.getHomeworkAudience()))))) {
            throw new IllegalArgumentException("作业发布后不能更改布置方式或转为比赛");
        }
        contest.setKind(kind);
        boolean classChange = req.getClazzIds() != null || req.getClazzId() != null;
        List<Long> classIds = classChange ? resolveClazzIds(cu, req.getClazzId(), req.getClazzIds())
                : clazzIdsOf(id, contest.getClazzId());
        if (converting) {
            if (!Contest.HOMEWORK_BY_CLASS.equals(homeworkAudience(req.getHomeworkAudience()))) {
                throw new IllegalArgumentException("比赛转为作业时请按班级布置");
            }
            contest.setHomeworkAudience(Contest.HOMEWORK_BY_CLASS);
        }
        if (contest.isClassHomework() && classIds.isEmpty()) {
            throw new IllegalArgumentException("请至少选择一个作业班级");
        }
        if (contest.isStudentHomework() && !classIds.isEmpty()) {
            throw new IllegalArgumentException("指定学生的作业不能同时选择班级");
        }
        if (req.getRule() != null && !req.getRule().isBlank()) {
            contest.setRule(ContestSupport.normalizeRule(req.getRule()));
        }
        if (req.getBeginAt() != null) {
            contest.setBeginAt(req.getBeginAt());
        }
        if (req.getEndAt() != null) {
            contest.setEndAt(req.getEndAt());
        }
        // 封榜配置：显式 false → 清空；否则 freezeEnabled / lockAt / lockMinutesBeforeEnd 任一变更则重算
        if (Boolean.FALSE.equals(req.getFreezeEnabled())) {
            contest.setLockAt(null);
        } else if (req.getFreezeEnabled() != null
                || req.getLockAt() != null
                || req.getLockMinutesBeforeEnd() != null) {
            contest.setLockAt(ContestSupport.resolveLockAt(req.getFreezeEnabled(), req.getLockAt(),
                    req.getLockMinutesBeforeEnd(), contest.getEndAt()));
        }
        if (req.getAudience() == null && req.getIsPublic() != null && !"homework".equals(contest.getKind())) {
            contest.setAudience(req.getIsPublic() ? "public" : "school");
        }
        contest.setIsPublic("public".equals(contest.getAudience()));
        requireCampusAudiencePlacement(contest);
        if (req.getAllowRegister() != null) {
            contest.setAllowRegister(req.getAllowRegister());
        }
        if (req.getProblemPublic() != null) {
            contest.setProblemPublic(req.getProblemPublic());
        }
        if (req.getHideProblems() != null) {
            contest.setHideProblems(req.getHideProblems());
        }
        if (req.getAllowLateSubmit() != null) {
            contest.setAllowLateSubmit(req.getAllowLateSubmit());
        }
        if (req.getClazzId() != null) {
            contest.setClazzId(resolveClazzId(cu, req.getClazzId()));
        }
        boolean clearLegacyClass = contest.getClazzId() != null
                && (contest.getHomeworkAudience() != null || (req.getClazzIds() != null && req.getClazzId() == null));
        if (clearLegacyClass) contest.setClazzId(null);
        if (contest.getHomeworkAudience() != null) {
            contest.setAudience("clazz");
            contest.setIsPublic(false);
            contest.setAllowRegister(false);
        }
        if (req.getArenaEnabled() != null) {
            contest.setArenaEnabled(req.getArenaEnabled());
        }
        if (req.getStudioEnabled() != null) {
            contest.setStudioEnabled(req.getStudioEnabled());
        }
        if (req.getScreenSwitchMonitor() != null) {
            contest.setScreenSwitchMonitor(req.getScreenSwitchMonitor());
        }
        if (req.getScreenSwitchLimit() != null) {
            contest.setScreenSwitchLimit(Math.max(0, Math.min(100, req.getScreenSwitchLimit())));
        }
        if (req.getAllowCopyPaste() != null) {
            contest.setAllowCopyPaste(req.getAllowCopyPaste());
        }
        if (req.getAllowedLanguages() != null) {
            contest.setAllowedLanguages(normalizeAllowedLanguages(req.getAllowedLanguages()));
        }
        if ("homework".equals(contest.getKind())) {
            contest.setArenaEnabled(false);
        }
        if (!Boolean.TRUE.equals(contest.getArenaEnabled())) {
            contest.setStudioEnabled(false);
            contest.setScreenSwitchMonitor(false);
            contest.setAllowCopyPaste(true);
            contest.setAllowedLanguages(null);
        }
        if (req.getShowRanking() != null) {
            contest.setShowRanking(req.getShowRanking());
        }
        if (req.getLadderEnabled() != null) {
            contest.setLadderEnabled(req.getLadderEnabled());
        }
        // 横幅图片：传入（含空串→清除，回到默认样式）则更新
        if (req.getBannerUrl() != null) {
            contest.setBannerUrl(ContestSupport.normalizeBannerUrl(req.getBannerUrl()));
        }
        // 首页轮播专用横幅：传入（含空串→清除）则更新，清除后首页沿用 bannerUrl
        if (req.getHomeBannerUrl() != null) {
            contest.setHomeBannerUrl(ContestSupport.normalizeBannerUrl(req.getHomeBannerUrl()));
        }
        // 作业恒不计入天梯
        if ("homework".equals(contest.getKind())) {
            contest.setLadderEnabled(false);
        }

        contest.setUpdatedAt(OffsetDateTime.now());
        contestMapper.updateById(contest);

        // 横幅图片：updateById 会跳过 null 字段，需用 LambdaUpdateWrapper 才能把 banner_url 清回 NULL
        if (req.getBannerUrl() != null) {
            contestMapper.update(null, new LambdaUpdateWrapper<Contest>()
                    .eq(Contest::getId, contest.getId())
                    .set(Contest::getBannerUrl, ContestSupport.normalizeBannerUrl(req.getBannerUrl())));
        }
        if (req.getHomeBannerUrl() != null) {
            contestMapper.update(null, new LambdaUpdateWrapper<Contest>()
                    .eq(Contest::getId, contest.getId())
                    .set(Contest::getHomeBannerUrl, ContestSupport.normalizeBannerUrl(req.getHomeBannerUrl())));
        }

        if (clearLegacyClass) {
            contestMapper.update(null, new LambdaUpdateWrapper<Contest>()
                    .eq(Contest::getId, id).set(Contest::getClazzId, null));
        }
        if (classChange || converting) {
            saveContestClazz(id, classIds);
        }

        if (req.getProblems() != null) {
            replaceProblems(contest.getId(), req.getProblems());
        }
        return getDetail(contest.getId());
    }

    /** 软删除比赛（deleted=true）。 */
    @Audit(action = "contest.delete", targetType = "contest", idArg = 0)
    @Transactional
    public void delete(Long id) {
        CurrentUser cu = PermissionService.require(PermKeys.CONTEST_DELETE, "仅教师或管理员可执行该操作");
        Contest contest = contestValidator.requireContest(id);
        contestValidator.assertCanWrite(contest, cu);
        AuditContext.before(contest);
        contest.setDeleted(true);
        contest.setUpdatedAt(OffsetDateTime.now());
        contestMapper.updateById(contest);
    }

    /** 学生自主报名（allow_register=true 且未结束）。 */
    @Audit(action = "contest.register", targetType = "contest", idArg = 0)
    @Transactional
    public void register(Long id) {
        CurrentUser cu = AuthUtils.requireUser();
        Contest contest = requireContestForUpdate(id);
        if (!contestValidator.isVisibleTo(contest, cu) || "clazz".equals(contest.getAudience())) {
            throw new AccessDeniedException("无权报名该比赛");
        }
        if (contest.getHomeworkAudience() != null || !Boolean.TRUE.equals(contest.getAllowRegister())) {
            throw new AccessDeniedException("该比赛未开放自主报名");
        }
        if (contest.getEndAt() != null && OffsetDateTime.now().isAfter(contest.getEndAt())) {
            throw new AccessDeniedException("比赛已结束，无法报名");
        }
        addParticipantQuietly(id, cu.id());
    }

    /** 批量添加参与者（教师/管理员，owner 规则）。 */
    @Audit(action = "contest.participants.add", targetType = "contest", idArg = 0)
    @Transactional
    public List<ParticipantVO> addParticipants(Long id, List<Long> userIds) {
        CurrentUser cu = PermissionService.require(PermKeys.CONTEST_PARTICIPANT, "仅教师或管理员可执行该操作");
        Contest contest = requireContestForUpdate(id);
        contestValidator.assertCanWrite(contest, cu);

        if (contest.isClassHomework()) {
            throw new IllegalArgumentException("按班级布置的作业请通过班级范围调整参与学生");
        }

        List<Long> ids = userIds == null ? List.of() : userIds.stream().distinct().toList();
        for (Long uid : ids) {
            User target = uid == null ? null : userMapper.selectById(uid);
            if (target == null) {
                throw new IllegalArgumentException("用户不存在: id=" + uid);
            }
            requireParticipantCampus(cu, target);
            addParticipantQuietly(id, uid);
        }
        return listParticipants(id);
    }

    /** 取某用户所属班级名（学生唯一；多条取 clazz_id 最小；无则 null，阶段185）。 */
    private String clazzNameOfUser(Long userId) {
        if (userId == null) {
            return null;
        }
        List<ClazzMember> ms = clazzMemberMapper.selectList(
                new LambdaQueryWrapper<ClazzMember>()
                        .eq(ClazzMember::getUserId, userId)
                        .orderByAsc(ClazzMember::getClazzId));
        if (ms.isEmpty()) {
            return null;
        }
        Clazz c = clazzMapper.selectById(ms.get(0).getClazzId());
        return c == null ? null : c.getName();
    }

    /** 参与者列表（教师/管理员，owner 规则；学生也可查看公开赛参与者名单）。 */
    /** 用户对比赛是否有参赛资格（报名 / 关联班级）；供榜单、参与者列表等鉴权复用。 */
    public boolean isEligibleFor(Contest contest, Long userId) {
        if (contest == null || userId == null) {
            return false;
        }
        return contestValidator.isEligible(contest, userId);
    }

    public List<ParticipantVO> listParticipants(Long id) {
        Contest contest = requireVisible(id);
        CurrentUser viewer = AuthUtils.currentUser();
        // 参与者名单（含用户名、班级、提交数）仅对立 staff 或参赛者本人可见，
        // 避免游客/非参赛学生在公开比赛里拿到整份选手名单。
        boolean staff = PermissionService.viewStaff(viewer, PermKeys.CONTEST_VIEW_STAFF);
        boolean eligible = viewer != null && contestValidator.isEligible(contest, viewer.id());
        if (!staff && !eligible) {
            throw new AccessDeniedException("无权查看该比赛的参与者列表");
        }
        List<ContestParticipant> parts = contest.isClassHomework() ? List.of() : participantMapper.selectList(
                new LambdaQueryWrapper<ContestParticipant>()
                        .eq(ContestParticipant::getContestId, id)
                        .orderByAsc(ContestParticipant::getJoinedAt));
        // 阶段183：被踢出（排除名单）用户集合；正常参与者恒不在内，仅作兜底展示。
        Set<Long> excluded = new LinkedHashSet<>();
        for (ContestExcludedUser ex : excludedUserMapper.selectList(
                new LambdaQueryWrapper<ContestExcludedUser>().eq(ContestExcludedUser::getContestId, id))) {
            excluded.add(ex.getUserId());
        }
        List<ParticipantVO> out = new ArrayList<>();
        Set<Long> seen = new LinkedHashSet<>();
        for (ContestParticipant cp : parts) {
            User u = userMapper.selectById(cp.getUserId());
            if (u == null) {
                continue;
            }
            seen.add(u.getId());
            ParticipantVO vo = new ParticipantVO();
            vo.setUserId(u.getId());
            vo.setUsername(u.getUsername());
            // 阶段55：非 staff 查看者看不到他人真名（本人恒可见）
            vo.setRealname(realnameMasker.mask(u.getRealname(), u.getId(), viewer));
            Long submitCount = recordMapper.selectCount(new LambdaQueryWrapper<Record>()
                    .eq(Record::getContestId, id)
                    .eq(Record::getUserId, u.getId()));
            vo.setSubmitCount(submitCount == null ? 0 : submitCount.intValue());
            // 阶段183：ranked 缺省视为 true（兼容历史数据）
            vo.setRanked(cp.getRanked() == null ? Boolean.TRUE : cp.getRanked());
            vo.setExcluded(excluded.contains(u.getId()));
            vo.setClazzName(clazzNameOfUser(u.getId()));
            vo.setFromClazz(Boolean.FALSE);
            out.add(vo);
        }

        // 合并「比赛圈定的班级」成员：创建/编辑比赛时选择的班级，其学生也是参赛人。
        // 这类成员没有 contest_participant 报名记录，但可参赛、可上榜，管理界面需一并展示。
        // 已被踢出（排除名单）的班级成员不展示（避免"踢了又回来"）。
        List<Long> participantClasses = contest.isClassHomework()
                ? contestClazzMapper.selectActiveClazzIds(id) : clazzIdsOf(id, contest.getClazzId());
        for (Long cid : participantClasses) {
            for (Long uid : contestValidator.classMemberUserIds(cid)) {
                if (uid == null || seen.contains(uid) || excluded.contains(uid)) {
                    continue;
                }
                User u = userMapper.selectById(uid);
                if (u == null) {
                    continue;
                }
                seen.add(uid);
                ParticipantVO vo = new ParticipantVO();
                vo.setUserId(u.getId());
                vo.setUsername(u.getUsername());
                vo.setRealname(realnameMasker.mask(u.getRealname(), u.getId(), viewer));
                Long submitCount = recordMapper.selectCount(new LambdaQueryWrapper<Record>()
                        .eq(Record::getContestId, id)
                        .eq(Record::getUserId, u.getId()));
                vo.setSubmitCount(submitCount == null ? 0 : submitCount.intValue());
                vo.setRanked(Boolean.TRUE);
                vo.setExcluded(Boolean.FALSE);
                vo.setClazzName(clazzNameOfUser(u.getId()));
                vo.setFromClazz(Boolean.TRUE);
                out.add(vo);
            }
        }
        return out;
    }

    /**
     * 设置某参赛人是否计入榜单（阶段183；教师/管理员，owner 规则）。
     * ranked=false 表示不计入榜单，但该参赛人仍可正常提交。
     */
    @Audit(action = "contest.participant.ranked", targetType = "contest", idArg = 0)
    @Transactional
    public List<ParticipantVO> setParticipantRanked(Long id, Long userId, boolean ranked) {
        CurrentUser cu = PermissionService.require(PermKeys.CONTEST_PARTICIPANT, "仅教师或管理员可执行该操作");
        Contest contest = contestValidator.requireContest(id);
        contestValidator.assertCanWrite(contest, cu);
        ContestParticipant cp = participantMapper.selectOne(new LambdaQueryWrapper<ContestParticipant>()
                .eq(ContestParticipant::getContestId, id)
                .eq(ContestParticipant::getUserId, userId));
        if (cp == null) {
            throw new ResourceNotFoundException("该用户不是本比赛参赛人: userId=" + userId);
        }
        participantMapper.update(null, new LambdaUpdateWrapper<ContestParticipant>()
                .eq(ContestParticipant::getContestId, id)
                .eq(ContestParticipant::getUserId, userId)
                .set(ContestParticipant::getRanked, ranked));
        return listParticipants(id);
    }

    /**
     * 踢出比赛（阶段183；教师/管理员，owner 规则）：删除参与记录（<b>保留其提交</b>），
     * 并写入「排除名单」使其提交亦不再计入榜单；重新加入时自动清除排除记录。
     */
    @Audit(action = "contest.participant.kick", targetType = "contest", idArg = 0)
    @Transactional
    public List<ParticipantVO> kickParticipant(Long id, Long userId) {
        CurrentUser cu = PermissionService.require(PermKeys.CONTEST_PARTICIPANT, "仅教师或管理员可执行该操作");
        Contest contest = requireContestForUpdate(id);
        contestValidator.assertCanWrite(contest, cu);
        if (contest.isClassHomework()) {
            throw new IllegalArgumentException("按班级布置的作业请通过班级范围调整参与学生");
        }
        if (contest.isStudentHomework() && countParticipants(contest) <= 1
                && contestValidator.isParticipant(id, userId)) {
            throw new IllegalArgumentException("按学生布置的作业至少须保留一位学生");
        }
        participantMapper.delete(new LambdaQueryWrapper<ContestParticipant>()
                .eq(ContestParticipant::getContestId, id)
                .eq(ContestParticipant::getUserId, userId));
        Long exists = excludedUserMapper.selectCount(new LambdaQueryWrapper<ContestExcludedUser>()
                .eq(ContestExcludedUser::getContestId, id)
                .eq(ContestExcludedUser::getUserId, userId));
        if (exists == null || exists == 0) {
            ContestExcludedUser ex = new ContestExcludedUser();
            ex.setContestId(id);
            ex.setUserId(userId);
            ex.setCreatedAt(OffsetDateTime.now());
            excludedUserMapper.insert(ex);
        }
        return listParticipants(id);
    }

    /**
     * 被踢出（排除名单）用户 id 列表（阶段184；教师/管理员，owner 规则）。
     * 用于「按班级加入参赛人」时跳过被踢出成员（不拉回）。
     */
    public List<Long> listExcludedUsers(Long id) {
        CurrentUser cu = PermissionService.require(PermKeys.CONTEST_PARTICIPANT, "仅教师或管理员可执行该操作");
        Contest contest = contestValidator.requireContest(id);
        contestValidator.assertCanWrite(contest, cu);
        List<Long> out = new ArrayList<>();
        for (ContestExcludedUser ex : excludedUserMapper.selectList(
                new LambdaQueryWrapper<ContestExcludedUser>().eq(ContestExcludedUser::getContestId, id))) {
            out.add(ex.getUserId());
        }
        return out;
    }

    // ------------------------------------------------------------------
    // 供 RecordService 调用的提交归属校验
    // ------------------------------------------------------------------

    /**
     * 校验当前用户能否以该题目参加该比赛提交（返回比赛实体）。
     * 教师/管理员跳过时间窗与参与校验（但题目仍须属于该比赛）。
     */
    public Contest validateContestSubmit(Long contestId, Long problemId) {
        return contestValidator.validateContestSubmit(contestId, problemId);
    }

    private static final java.util.Set<String> VALID_CONTEST_LANGS = java.util.Set.of("cpp", "python", "java");

    private static String normalizeAllowedLanguages(String raw) {
        if (raw == null || raw.isBlank()) return null;
        java.util.LinkedHashSet<String> kept = new java.util.LinkedHashSet<>();
        for (String part : raw.split(",")) {
            String lang = part.trim().toLowerCase(java.util.Locale.ROOT);
            if (VALID_CONTEST_LANGS.contains(lang)) kept.add(lang);
        }
        return kept.isEmpty() ? null : String.join(",", kept);
    }

    // ------------------------------------------------------------------
    // 权限辅助
    // ------------------------------------------------------------------

    /** 校验当前用户可写（owner 规则），返回比赛。 */
    public Contest requireWritable(Long id) {
        return contestValidator.requireWritable(id);
    }

    /** 校验当前用户可见（公开 / 参与者 / 教师管理员），返回比赛。 */
    public Contest requireVisible(Long id) {
        return contestValidator.requireVisible(id);
    }

    /**
     * 取比赛（<b>不校验可见性</b>，供内部判断赛制等）；不存在 / 已软删返回 null。
     * 阶段180：RecordService 的 OI 盲测保护按赛制判定用。
     */
    public Contest findByIdOrNull(Long id) {
        if (id == null) {
            return null;
        }
        Contest c = contestMapper.selectById(id);
        if (c == null || Boolean.TRUE.equals(c.getDeleted())) {
            return null;
        }
        return c;
    }

    /** 某班级的全部成员用户 id（供榜单聚合班级成员）。 */
    public List<Long> classMemberUserIds(Long clazzId) {
        return contestValidator.classMemberUserIds(clazzId);
    }

    /** 某比赛关联的「所有班级」的全体学生 id（去重；供榜单参与者集合）。 */
    public List<Long> contestClassMemberUserIds(Contest contest) {
        if (contest.isClassHomework()) return contestValidator.homeworkClassStudents(contest);
        if (contest.isStudentHomework()) return List.of();
        java.util.LinkedHashSet<Long> out = new java.util.LinkedHashSet<>();
        for (Long cid : clazzIdsOf(contest.getId(), contest.getClazzId())) {
            out.addAll(contestValidator.classMemberUserIds(cid));
        }
        return new java.util.ArrayList<>(out);
    }

    private void addParticipantQuietly(Long contestId, Long userId) {
        // 阶段183：重新加入 → 清除「排除名单」记录（恢复榜单资格）
        excludedUserMapper.delete(new LambdaQueryWrapper<ContestExcludedUser>()
                .eq(ContestExcludedUser::getContestId, contestId)
                .eq(ContestExcludedUser::getUserId, userId));
        if (contestValidator.isParticipant(contestId, userId)) {
            return;
        }
        ContestParticipant cp = new ContestParticipant();
        cp.setContestId(contestId);
        cp.setUserId(userId);
        cp.setJoinedAt(OffsetDateTime.now());
        cp.setRanked(true);
        participantMapper.insert(cp);
        // 成为比赛参与者 → 授予「初登赛场」徽章（幂等、静默失败）
        badgeService.awardFirstContestQuietly(userId);
    }

    /** 全量重写题目列表（创建/更新共用）。 */
    private void replaceProblems(Long contestId, List<ContestCreateRequest.ProblemItem> items) {
        contestProblemMapper.deleteByContestId(contestId);
        List<ContestCreateRequest.ProblemItem> list = items == null ? List.of() : items;
        int order = 0;
        for (ContestCreateRequest.ProblemItem item : list) {
            Problem problem = resolveProblem(item);
            ContestProblem cp = new ContestProblem();
            cp.setContestId(contestId);
            cp.setProblemId(problem.getId());
            cp.setDisplayOrder(item.getDisplayOrder() == null ? order : item.getDisplayOrder());
            cp.setScore(item.getScore() == null || item.getScore() <= 0 ? 100 : item.getScore());
            contestProblemMapper.insert(cp);
            order++;
        }
    }

    private Problem resolveProblem(ContestCreateRequest.ProblemItem item) {
        if (item.getProblemId() == null) {
            throw new IllegalArgumentException("每个题目需提供 problemId");
        }
        Problem p = problemMapper.selectById(item.getProblemId());
        if (p == null || Boolean.TRUE.equals(p.getDeleted())) {
            throw new ResourceNotFoundException("题目不存在: id=" + item.getProblemId());
        }
        problemData.requireReady(p);
        return p;
    }

    // ------------------------------------------------------------------
    // 内部辅助
    // ------------------------------------------------------------------

    private List<Long> contestIdsOfParticipant(Long userId) {
        return participantMapper.selectList(new LambdaQueryWrapper<ContestParticipant>()
                .eq(ContestParticipant::getUserId, userId))
                .stream().map(ContestParticipant::getContestId).toList();
    }

    private int countProblems(Long contestId) {
        Long c = contestProblemMapper.selectCount(new LambdaQueryWrapper<ContestProblem>()
                .eq(ContestProblem::getContestId, contestId));
        return c == null ? 0 : c.intValue();
    }

    private int countParticipants(Contest contest) {
        if (contest.isClassHomework()) return contestValidator.homeworkClassStudents(contest).size();
        Long contestId = contest.getId();
        Long c = participantMapper.selectCount(new LambdaQueryWrapper<ContestParticipant>()
                .eq(ContestParticipant::getContestId, contestId));
        return c == null ? 0 : c.intValue();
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

    private String clazzNameOf(Long clazzId) {
        if (clazzId == null) {
            return null;
        }
        Clazz c = clazzMapper.selectById(clazzId);
        return c == null ? null : c.getName();
    }

    /** 校验班级存在并返回 id（为 null 时返回 null）。 */
    private Long resolveClazzId(CurrentUser actor, Long clazzId) {
        if (clazzId == null) {
            return null;
        }
        Clazz c = clazzMapper.selectById(clazzId);
        if (c == null || Boolean.TRUE.equals(c.getDeleted())) {
            throw new ResourceNotFoundException("班级不存在: id=" + clazzId);
        }
        if (!campusScope.withinCampus(actor, c.getCampusId(), PermKeys.CONTEST_EDIT_SCHOOL)) {
            throw new AccessDeniedException("无权指定其他校区的教学班");
        }
        return clazzId;
    }

    /** 合并 clazzId（单值、兼容）与 clazzIds（多值）→ 去重后的班级 id 列表（逐个校验存在）。 */
    private List<Long> resolveClazzIds(CurrentUser actor, Long clazzId, List<Long> clazzIds) {
        java.util.LinkedHashSet<Long> set = new java.util.LinkedHashSet<>();
        if (clazzId != null) {
            set.add(resolveClazzId(actor, clazzId));
        }
        if (clazzIds != null) {
            for (Long cid : clazzIds) {
                if (cid != null) {
                    set.add(resolveClazzId(actor, cid));
                }
            }
        }
        return new java.util.ArrayList<>(set);
    }

    private Contest requireContestForUpdate(Long id) {
        Contest contest = contestMapper.selectOne(new LambdaQueryWrapper<Contest>()
                .eq(Contest::getId, id).eq(Contest::getDeleted, false).last("FOR UPDATE"));
        if (contest == null) throw new ResourceNotFoundException("比赛不存在: id=" + id);
        return contest;
    }

    private static String homeworkAudience(String audience) {
        if (audience == null || audience.isBlank()) return Contest.HOMEWORK_BY_CLASS;
        if (Contest.HOMEWORK_BY_CLASS.equals(audience) || Contest.HOMEWORK_BY_STUDENTS.equals(audience)) return audience;
        throw new IllegalArgumentException("无效的作业布置方式");
    }

    private List<Long> validateNewHomeworkAudience(CurrentUser actor, boolean homework, String audience,
                                                   List<Long> classes, List<Long> participantIds) {
        List<Long> students = participantIds == null ? List.of() : participantIds.stream().distinct().toList();
        if (!homework) {
            if (audience != null || !students.isEmpty()) throw new IllegalArgumentException("比赛无需设置作业布置方式");
            return List.of();
        }
        if (Contest.HOMEWORK_BY_CLASS.equals(homeworkAudience(audience))) {
            if (classes.isEmpty() || !students.isEmpty()) {
                throw new IllegalArgumentException("按班级布置时请至少选择一个班级");
            }
            return List.of();
        }
        if (!classes.isEmpty() || students.isEmpty()) {
            throw new IllegalArgumentException("按学生布置时请至少选择一位学生");
        }
        if (students.stream().anyMatch(id -> id == null || id <= 0)) {
            throw new IllegalArgumentException("指定学生名单中有不存在的用户");
        }
        List<User> targets = userMapper.selectBatchIds(students);
        if (targets.size() != students.size()) {
            throw new IllegalArgumentException("指定学生名单中有不存在的用户");
        }
        targets.forEach(target -> requireParticipantCampus(actor, target));
        return students;
    }

    private void requireParticipantCampus(CurrentUser actor, User target) {
        if (!campusScope.withinCampus(actor, target.getCampusId(), PermKeys.CONTEST_EDIT_SCHOOL)) {
            throw new AccessDeniedException("无权指定其他校区的用户");
        }
    }

    /** 全量覆盖某比赛的关联班级。 */
    private void saveContestClazz(Long contestId, List<Long> clazzIds) {
        contestClazzMapper.delete(new LambdaQueryWrapper<ContestClazz>()
                .eq(ContestClazz::getContestId, contestId));
        if (clazzIds == null) {
            return;
        }
        for (Long cid : clazzIds) {
            if (cid == null) {
                continue;
            }
            ContestClazz cc = new ContestClazz();
            cc.setContestId(contestId);
            cc.setClazzId(cid);
            contestClazzMapper.insert(cc);
        }
    }

    /** 某比赛关联的班级 id 列表（新表 ∪ 旧单列，去重）。 */
    private List<Long> clazzIdsOf(Long contestId, Long legacyClazzId) {
        java.util.LinkedHashSet<Long> set = new java.util.LinkedHashSet<>();
        if (legacyClazzId != null) {
            set.add(legacyClazzId);
        }
        List<Long> ids = contestClazzMapper.selectClazzIds(contestId);
        if (ids != null) {
            set.addAll(ids);
        }
        return new java.util.ArrayList<>(set);
    }
}
