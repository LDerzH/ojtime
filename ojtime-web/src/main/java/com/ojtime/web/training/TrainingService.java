package com.ojtime.web.training;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.ojtime.web.audit.Audit;
import com.ojtime.web.audit.AuditContext;
import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.clazz.ClazzService;
import com.ojtime.web.clazz.entity.Clazz;
import com.ojtime.web.clazz.mapper.ClazzMapper;
import com.ojtime.web.common.ResourceNotFoundException;
import com.ojtime.web.limit.ContentLimitService;
import com.ojtime.web.limit.LimitSettings;
import com.ojtime.web.problem.entity.Problem;
import com.ojtime.web.problem.mapper.ProblemMapper;
import com.ojtime.web.problem.ProblemDataStorageService;
import com.ojtime.web.record.entity.User;
import com.ojtime.web.record.mapper.RecordMapper;
import com.ojtime.web.record.mapper.UserMapper;
import com.ojtime.web.record.SubmitStatusSupport;
import com.ojtime.web.training.dto.TrainingCreateRequest;
import com.ojtime.web.training.dto.TrainingDetailVO;
import com.ojtime.web.training.dto.TrainingListItemVO;
import com.ojtime.web.training.dto.TrainingPageVO;
import com.ojtime.web.training.dto.TrainingProblemVO;
import com.ojtime.web.training.dto.TrainingUpdateRequest;
import com.ojtime.web.training.entity.Training;
import com.ojtime.web.training.entity.TrainingProblem;
import com.ojtime.web.training.mapper.TrainingMapper;
import com.ojtime.web.training.mapper.TrainingProblemMapper;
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
 * 训练题单服务：教师把若干题目组织成有序题单，下发到班级或全体；学生可见并按序练习。
 *
 * <p>权限规则（阶段 8）：</p>
 * <ul>
 *   <li>列表/详情：管理员看全部；其余用户看「全体可见」题单 + 自己创建的题单 + 自己所在班级的题单。</li>
 *   <li>创建：教师/管理员。</li>
 *   <li>更新/删除：管理员任意；教师仅能操作自己创建的题单（owner 规则）。</li>
 *   <li>完成情况：学生视角返回每题是否已 AC（基于提交记录实时计算）。</li>
 * </ul>
 */
@Service
public class TrainingService {

    /** 可见范围：全体可见 */
    private static final String VIS_PUBLIC = "public";
    /** 可见范围：下发班级可见 */
    private static final String VIS_CLAZZ = "clazz";
    /** 可见范围：仅创建者本人可见 */
    private static final String VIS_PRIVATE = "private";

    private final TrainingMapper trainingMapper;
    private final TrainingProblemMapper trainingProblemMapper;
    private final ProblemMapper problemMapper;
    private final ProblemDataStorageService problemData;
    private final UserMapper userMapper;
    private final RecordMapper recordMapper;
    private final ClazzMapper clazzMapper;
    private final ClazzService clazzService;
    private final com.ojtime.web.clazz.CampusScope campusScope;

    public TrainingService(TrainingMapper trainingMapper,
                           TrainingProblemMapper trainingProblemMapper,
                           ProblemMapper problemMapper,
                           ProblemDataStorageService problemData,
                           UserMapper userMapper,
                           RecordMapper recordMapper,
                           ClazzMapper clazzMapper,
                           ClazzService clazzService,
                           com.ojtime.web.clazz.CampusScope campusScope) {
        this.trainingMapper = trainingMapper;
        this.trainingProblemMapper = trainingProblemMapper;
        this.problemMapper = problemMapper;
        this.problemData = problemData;
        this.userMapper = userMapper;
        this.recordMapper = recordMapper;
        this.clazzMapper = clazzMapper;
        this.clazzService = clazzService;
        this.campusScope = campusScope;
    }

    // ------------------------------------------------------------------
    // 列表
    // ------------------------------------------------------------------

    public TrainingPageVO list(long page, long size, String keyword) {
        // 148：列表接口对游客开放，未登录时 cu 为 null（不再 requireUser 抛 401）。
        CurrentUser cu = AuthUtils.currentUser();
        long p = Math.max(1, page);
        long s = Math.min(Math.max(1, size), 100);

        LambdaQueryWrapper<Training> qw = new LambdaQueryWrapper<>();
        qw.eq(Training::getDeleted, false);
        if (keyword != null && !keyword.isBlank()) {
            qw.apply("lower(title) LIKE lower({0})", "%" + keyword.trim() + "%");
        }

        // 多校区改造 R6b：training.edit.any = 校区内任意；跨校区需 training.edit.school
        boolean canSeeAll = cu != null && PermissionService.has(cu, PermKeys.TRAINING_EDIT_SCHOOL);
        if (!canSeeAll && cu != null && PermissionService.has(cu, PermKeys.TRAINING_EDIT_ANY)) {
            Long own = campusScope.campusIdOf(cu);
            if (own != null) {
                qw.eq(Training::getCampusId, own);
                canSeeAll = true;
            }
        }
        if (!canSeeAll) {
            // 游客（cu == null）：仅「全体可见」（public）题单；
            // 登录用户：额外可见自己创建的（含自己的 private / clazz）+ 自己所在班级的（clazz）题单。
            // 兼容历史行：visibility 为空时回退按 is_public 判断。
            qw.and(w -> {
                w.and(pub -> pub.eq(Training::getVisibility, VIS_PUBLIC)
                        .or(q -> q.isNull(Training::getVisibility).eq(Training::getIsPublic, true)));
                if (cu != null) {
                    w.or().eq(Training::getOwnerId, cu.id());
                    List<Long> myClazzIds = clazzService.memberClazzIds(cu.id());
                    if (!myClazzIds.isEmpty()) {
                        // 仅 clazz 档题单会带 clazz_id；private 档 clazz_id=null 天然不匹配。
                        w.or().in(Training::getClazzId, myClazzIds);
                    }
                }
            });
        }

        qw.orderByDesc(Training::getCreatedAt);
        Page<Training> result = trainingMapper.selectPage(new Page<>(p, s), qw);

        TrainingPageVO vo = new TrainingPageVO();
        vo.setTotal(result.getTotal());
        vo.setPage(result.getCurrent());
        vo.setSize(result.getSize());
        for (Training t : result.getRecords()) {
            vo.getItems().add(toListItem(t));
        }
        return vo;
    }

    // ------------------------------------------------------------------
    // 详情
    // ------------------------------------------------------------------

    public TrainingDetailVO getDetail(Long id) {
        CurrentUser cu = AuthUtils.requireUser();
        Training training = requireVisible(id);

        TrainingDetailVO vo = new TrainingDetailVO();
        vo.setId(training.getId());
        vo.setTitle(training.getTitle());
        vo.setDescription(training.getDescription());
        vo.setIsPublic(training.getIsPublic());
        vo.setVisibility(visibilityOf(training));
        vo.setClazzId(training.getClazzId());
        vo.setClazzName(clazzNameOf(training.getClazzId()));
        vo.setOwnerId(training.getOwnerId());
        vo.setCampusId(training.getCampusId());
        User owner = training.getOwnerId() == null ? null : userMapper.selectById(training.getOwnerId());
        vo.setOwnerUsername(owner == null ? null : owner.getUsername());
        vo.setCreatedAt(training.getCreatedAt());

        List<TrainingProblem> tps = trainingProblemMapper.selectList(
                new LambdaQueryWrapper<TrainingProblem>()
                        .eq(TrainingProblem::getTrainingId, id)
                        .orderByAsc(TrainingProblem::getSortOrder));
        Map<Long, Problem> problemMap = loadProblemMap(tps);
        Map<Long, RecordMapper.UserProblemStatus> statusMap = myProblemStatusMap(cu.id(), problemMap.keySet());
        boolean isStudent = !PermissionService.viewStaff(cu, PermKeys.TRAINING_VIEW_STAFF);

        int completed = 0;
        for (TrainingProblem tp : tps) {
            TrainingProblemVO pvo = new TrainingProblemVO();
            pvo.setProblemId(tp.getProblemId());
            pvo.setSortOrder(tp.getSortOrder());
            Problem pr = problemMap.get(tp.getProblemId());
            if (pr != null) {
                pvo.setPid(pr.getPid());
                pvo.setTitle(pr.getTitle());
                pvo.setDifficulty(pr.getDifficulty());
            }
            // 当前登录用户在该题的状态：AC / 最高分 / 无（null）
            RecordMapper.UserProblemStatus st = statusMap.get(tp.getProblemId());
            String myStatus = st == null
                    ? null
                    : SubmitStatusSupport.format(st.getAc(), st.getMaxScore());
            pvo.setMyStatus(myStatus);
            if (isStudent) {
                boolean solved = "AC".equals(myStatus);
                pvo.setSolved(solved);
                if (solved) {
                    completed++;
                }
            }
            vo.getProblems().add(pvo);
        }
        vo.setProblemCount(tps.size());
        vo.setCompletedCount(isStudent ? completed : null);
        return vo;
    }

    // ------------------------------------------------------------------
    // 写操作
    // ------------------------------------------------------------------

    @Audit(action = "training.create", targetType = "training")
    @Transactional
    /** 当前用户所属校区（多校区改造 P3b）。 */
    private Long campusIdOf(CurrentUser cu) {
        if (cu == null) {
            return null;
        }
        var u = userMapper.selectById(cu.id());
        return u == null ? null : u.getCampusId();
    }

    public TrainingDetailVO create(TrainingCreateRequest req) {
        CurrentUser cu = AuthUtils.requireUser();

        String title = trim(req.getTitle());
        if (title.isEmpty()) {
            throw new IllegalArgumentException("题单标题不能为空");
        }
        ContentLimitService.check(LimitSettings.TRAINING_TITLE, title);
        ContentLimitService.check(LimitSettings.TRAINING_DESCRIPTION, req.getDescription());
        // 三档可见范围：public / clazz / private。
        String visibility = resolveCreateVisibility(req);
        Long clazzId = null;
        if (VIS_CLAZZ.equals(visibility)) {
            requireClassAssignment(cu);
            clazzId = req.getClazzId();
            if (clazzId == null) {
                throw new IllegalArgumentException("下发班级题单需指定 clazzId");
            }
            if (clazzMapper.selectById(clazzId) == null) {
                throw new ResourceNotFoundException("班级不存在: id=" + clazzId);
            }
        }
        boolean isPublic = VIS_PUBLIC.equals(visibility);

        Training training = new Training();
        training.setTitle(title);
        training.setDescription(req.getDescription());
        training.setOwnerId(cu.id());
        training.setCampusId(campusIdOf(cu));
        training.setVisibility(visibility);
        training.setIsPublic(isPublic);
        training.setClazzId(clazzId);
        training.setDeleted(false);
        trainingMapper.insert(training);

        replaceProblems(training.getId(), req.getProblems(), cu);
        return getDetail(training.getId());
    }

    @Audit(action = "training.update", targetType = "training", idArg = 0)
    @Transactional
    public TrainingDetailVO update(Long id, TrainingUpdateRequest req) {
        CurrentUser cu = AuthUtils.requireUser();
        Training training = requireTraining(id);
        assertCanWrite(training, cu);
        AuditContext.before(training);

        if (req.getTitle() != null && !req.getTitle().isBlank()) {
            training.setTitle(trim(req.getTitle()));
        }
        if (req.getDescription() != null) {
            training.setDescription(req.getDescription());
        }
        ContentLimitService.check(LimitSettings.TRAINING_TITLE, training.getTitle());
        ContentLimitService.check(LimitSettings.TRAINING_DESCRIPTION, training.getDescription());
        // 可见范围更新：优先显式 visibility；否则按 isPublic/clazzId 兼容推导。
        String visibility = visibilityOf(training);
        Long clazzId = training.getClazzId();
        String explicit = normalizeVisibility(req.getVisibility());
        if (explicit != null) {
            visibility = explicit;
            if (VIS_CLAZZ.equals(visibility) && req.getClazzId() != null) {
                clazzId = req.getClazzId();
            }
        } else {
            if (req.getIsPublic() != null) {
                visibility = req.getIsPublic() ? VIS_PUBLIC : (clazzId != null ? VIS_CLAZZ : VIS_PRIVATE);
            }
            if (req.getClazzId() != null) {
                clazzId = req.getClazzId();
                if (!VIS_PUBLIC.equals(visibility)) {
                    visibility = VIS_CLAZZ;
                }
            }
        }
        if (VIS_CLAZZ.equals(visibility)) {
            requireClassAssignment(cu);
            if (clazzId == null) {
                throw new IllegalArgumentException("下发班级题单需指定 clazzId");
            }
            if (clazzMapper.selectById(clazzId) == null) {
                throw new ResourceNotFoundException("班级不存在: id=" + clazzId);
            }
        } else {
            clazzId = null;
        }
        training.setVisibility(visibility);
        training.setIsPublic(VIS_PUBLIC.equals(visibility));
        training.setClazzId(clazzId);

        training.setUpdatedAt(OffsetDateTime.now());
        trainingMapper.updateById(training);
        // 可见范围三字段可能含 null（如 clazz→private 需清空 clazz_id / public 需清空 clazz_id）；
        // updateById 默认跳过 null 字段，故用 UpdateWrapper 显式写三字段，保证与 visibility 同步、避免脏 clazz_id 泄漏。
        trainingMapper.update(null, new LambdaUpdateWrapper<Training>()
                .eq(Training::getId, training.getId())
                .set(Training::getVisibility, visibility)
                .set(Training::getIsPublic, VIS_PUBLIC.equals(visibility))
                .set(Training::getClazzId, clazzId));

        if (req.getProblems() != null) {
            replaceProblems(training.getId(), req.getProblems(), cu);
        }
        return getDetail(training.getId());
    }

    /** 软删除题单。 */
    @Audit(action = "training.delete", targetType = "training", idArg = 0)
    @Transactional
    public void delete(Long id) {
        CurrentUser cu = AuthUtils.requireUser();
        Training training = requireTraining(id);
        assertCanWrite(training, cu);
        if (!cu.id().equals(training.getOwnerId()) && !PermissionService.has(cu, PermKeys.TRAINING_DELETE)) {
            throw new AccessDeniedException("没有删除该题单的权限");
        }
        AuditContext.before(training);
        training.setDeleted(true);
        training.setUpdatedAt(OffsetDateTime.now());
        trainingMapper.updateById(training);
    }

    // ------------------------------------------------------------------
    // 权限辅助
    // ------------------------------------------------------------------

    private Training requireTraining(Long id) {
        Training training = trainingMapper.selectById(id);
        if (training == null || Boolean.TRUE.equals(training.getDeleted())) {
            throw new ResourceNotFoundException("题单不存在: id=" + id);
        }
        return training;
    }

    /** 校验当前用户可见，返回题单。 */
    private Training requireVisible(Long id) {
        Training training = requireTraining(id);
        CurrentUser cu = AuthUtils.requireUser();
        if (PermissionService.has(cu, PermKeys.TRAINING_EDIT_ANY) && withinCampus(cu, training)) {
            return training;
        }
        String visibility = visibilityOf(training);
        if (VIS_PUBLIC.equals(visibility)) {
            return training;
        }
        if (training.getOwnerId() != null && training.getOwnerId().equals(cu.id())) {
            return training;
        }
        if (VIS_CLAZZ.equals(visibility)
                && training.getClazzId() != null
                && clazzService.isMember(training.getClazzId(), cu.id())) {
            return training;
        }
        throw new ResourceNotFoundException("题单不存在: id=" + id);
    }

    private static void requireClassAssignment(CurrentUser user) {
        if (!PermissionService.has(user, PermKeys.TRAINING_CREATE)) {
            throw new AccessDeniedException("没有下发班级题单的权限");
        }
    }

    /** 校区内可见 / 可写：校级（training.edit.school）或同校区。 */
    private boolean withinCampus(CurrentUser cu, Training training) {
        if (campusScope.canCross(cu, PermKeys.TRAINING_EDIT_SCHOOL)) {
            return true;
        }
        Long own = campusScope.campusIdOf(cu);
        return own != null && own.equals(training.getCampusId());
    }

    private void assertCanWrite(Training training, CurrentUser cu) {
        if (PermissionService.has(cu, PermKeys.TRAINING_EDIT_ANY) && withinCampus(cu, training)) {
            return;
        }
        if (cu.id().equals(training.getOwnerId())) {
            return;
        }
        throw new AccessDeniedException("仅题单创建者或管理员可执行该操作");
    }

    // ------------------------------------------------------------------
    // 内部辅助
    // ------------------------------------------------------------------

    private void replaceProblems(Long trainingId, List<TrainingCreateRequest.ProblemItem> items, CurrentUser user) {
        trainingProblemMapper.deleteByTrainingId(trainingId);
        List<TrainingCreateRequest.ProblemItem> list = items == null ? List.of() : items;
        int order = 0;
        for (TrainingCreateRequest.ProblemItem item : list) {
            Problem problem = resolveProblem(item, user);
            TrainingProblem tp = new TrainingProblem();
            tp.setTrainingId(trainingId);
            tp.setProblemId(problem.getId());
            tp.setSortOrder(item.getSortOrder() == null ? order : item.getSortOrder());
            trainingProblemMapper.insert(tp);
            order++;
        }
    }

    private Problem resolveProblem(TrainingCreateRequest.ProblemItem item, CurrentUser user) {
        if (item.getProblemId() == null) {
            throw new IllegalArgumentException("每个题目需提供 problemId");
        }
        Problem p = problemMapper.selectById(item.getProblemId());
        if (p == null || Boolean.TRUE.equals(p.getDeleted())
                || (Boolean.FALSE.equals(p.getIsPublic())
                    && !PermissionService.viewStaff(user, PermKeys.PROBLEM_VIEW_STAFF))) {
            throw new ResourceNotFoundException("题目不存在: id=" + item.getProblemId());
        }
        problemData.requireReady(p);
        return p;
    }

    private Map<Long, Problem> loadProblemMap(List<TrainingProblem> tps) {
        if (tps.isEmpty()) {
            return Map.of();
        }
        Set<Long> ids = new LinkedHashSet<>();
        for (TrainingProblem tp : tps) {
            ids.add(tp.getProblemId());
        }
        Map<Long, Problem> map = new HashMap<>();
        for (Problem p : problemMapper.selectBatchIds(new ArrayList<>(ids))) {
            map.put(p.getId(), p);
        }
        return map;
    }

    /** 当前用户在这些题目上的提交状态（最高分 + 是否 AC）。 */
    private Map<Long, RecordMapper.UserProblemStatus> myProblemStatusMap(Long userId, Set<Long> problemIds) {
        if (problemIds.isEmpty()) {
            return Map.of();
        }
        Map<Long, RecordMapper.UserProblemStatus> map = new HashMap<>();
        for (RecordMapper.UserProblemStatus st
                : recordMapper.selectUserProblemStatuses(userId, new ArrayList<>(problemIds))) {
            map.put(st.getProblemId(), st);
        }
        return map;
    }

    private TrainingListItemVO toListItem(Training t) {
        TrainingListItemVO item = new TrainingListItemVO();
        item.setId(t.getId());
        item.setTitle(t.getTitle());
        item.setDescription(t.getDescription());
        item.setIsPublic(t.getIsPublic());
        item.setVisibility(visibilityOf(t));
        item.setClazzId(t.getClazzId());
        item.setClazzName(clazzNameOf(t.getClazzId()));
        item.setOwnerId(t.getOwnerId());
        item.setCampusId(t.getCampusId());
        User owner = t.getOwnerId() == null ? null : userMapper.selectById(t.getOwnerId());
        item.setOwnerUsername(owner == null ? null : owner.getUsername());
        item.setProblemCount(countProblems(t.getId()));
        item.setCreatedAt(t.getCreatedAt());
        return item;
    }

    private int countProblems(Long trainingId) {
        Long c = trainingProblemMapper.selectCount(new LambdaQueryWrapper<TrainingProblem>()
                .eq(TrainingProblem::getTrainingId, trainingId));
        return c == null ? 0 : c.intValue();
    }

    private String clazzNameOf(Long clazzId) {
        if (clazzId == null) {
            return null;
        }
        Clazz c = clazzMapper.selectById(clazzId);
        return c == null ? null : c.getName();
    }

    private static String trim(String s) {
        return s == null ? "" : s.trim();
    }

    /** 校验并规范化可见范围字符串；空白视为未提供（返回 null），非法值抛 400。 */
    private static String normalizeVisibility(String raw) {
        if (raw == null) {
            return null;
        }
        String v = raw.trim().toLowerCase();
        if (v.isEmpty()) {
            return null;
        }
        if (!VIS_PUBLIC.equals(v) && !VIS_CLAZZ.equals(v) && !VIS_PRIVATE.equals(v)) {
            throw new IllegalArgumentException("可见范围取值非法：" + raw);
        }
        return v;
    }

    /** 创建时确定可见范围：优先显式 visibility，否则按 isPublic/clazzId 兼容推导（默认 private）。 */
    private static String resolveCreateVisibility(TrainingCreateRequest req) {
        String v = normalizeVisibility(req.getVisibility());
        if (v != null) {
            return v;
        }
        if (Boolean.TRUE.equals(req.getIsPublic())) {
            return VIS_PUBLIC;
        }
        if (req.getClazzId() != null) {
            return VIS_CLAZZ;
        }
        return VIS_PRIVATE;
    }

    /** 题单实际可见范围（兼容历史行 visibility 为空的回退推导）。 */
    private static String visibilityOf(Training t) {
        String v = normalizeVisibility(t.getVisibility());
        if (v != null) {
            return v;
        }
        if (Boolean.TRUE.equals(t.getIsPublic())) {
            return VIS_PUBLIC;
        }
        return t.getClazzId() != null ? VIS_CLAZZ : VIS_PRIVATE;
    }
}
