package com.ojtime.web.stats;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.auth.perm.RealnameMasker;
import com.ojtime.web.clazz.ClazzService;
import com.ojtime.web.clazz.entity.Clazz;
import com.ojtime.web.clazz.entity.ClazzMember;
import com.ojtime.web.clazz.mapper.ClazzMapper;
import com.ojtime.web.clazz.mapper.ClazzMemberMapper;
import com.ojtime.web.common.ResourceNotFoundException;
import com.ojtime.web.record.dto.RecordListItemVO;
import com.ojtime.web.record.entity.User;
import com.ojtime.web.record.mapper.UserMapper;
import com.ojtime.web.stats.dto.ClazzOverviewVO;
import com.ojtime.web.stats.dto.MatrixCellRow;
import com.ojtime.web.stats.dto.MatrixCellVO;
import com.ojtime.web.stats.dto.ProblemBriefVO;
import com.ojtime.web.stats.dto.StudentBriefVO;
import com.ojtime.web.stats.dto.StudentStatsVO;
import com.ojtime.web.stats.dto.StuckVO;
import com.ojtime.web.stats.dto.TrainingMatrixVO;
import com.ojtime.web.stats.mapper.StatsMapper;
import com.ojtime.web.training.entity.Training;
import com.ojtime.web.training.mapper.TrainingMapper;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 学生进度看板服务。
 *
 * <p>权限点 {@link PermKeys#STATS_VIEW}（teacher 起）；可见范围沿用班级归属判定：
 * 管理员任意班级，教师仅自己创建 / 自己作为班内教师（role=1）加入的班级，其余 403。</p>
 *
 * <p>统计口径见各 DTO 注释；所有统计都在 SQL 层聚合，避免 N+1。</p>
 */
@Service
public class StatsService {

    /** 学生详情「近期提交」返回条数上限。 */
    private static final int RECENT_LIMIT = 20;

    private final StatsMapper statsMapper;
    private final ClazzMapper clazzMapper;
    private final ClazzMemberMapper clazzMemberMapper;
    private final TrainingMapper trainingMapper;
    private final UserMapper userMapper;
    private final ClazzService clazzService;
    private final com.ojtime.web.clazz.CampusScope campusScope;

    private final RealnameMasker realnameMasker;

    public StatsService(
                      RealnameMasker realnameMasker,
                  StatsMapper statsMapper,
                        ClazzMapper clazzMapper,
                        ClazzMemberMapper clazzMemberMapper,
                        TrainingMapper trainingMapper,
                        UserMapper userMapper,
                        ClazzService clazzService,
                        com.ojtime.web.clazz.CampusScope campusScope) {

        this.realnameMasker = realnameMasker;
        this.statsMapper = statsMapper;
        this.clazzMapper = clazzMapper;
        this.clazzMemberMapper = clazzMemberMapper;
        this.trainingMapper = trainingMapper;
        this.userMapper = userMapper;
        this.clazzService = clazzService;
        this.campusScope = campusScope;
    }

    // ------------------------------------------------------------------
    // 班级概览
    // ------------------------------------------------------------------

    public List<ClazzOverviewVO> clazzOverview(Long clazzId) {
        CurrentUser cu = PermissionService.require(PermKeys.STATS_VIEW, "无权限查看进度看板");
        assertClazzVisible(cu, clazzId);

        List<ClazzOverviewVO> list = statsMapper.overviewByClazz(clazzId);
        for (ClazzOverviewVO vo : list) {
            vo.setRate(rate(vo.getAcCount(), vo.getSubmitCount()));
            // 阶段55：防御性裁剪（本接口需 stats.view＝staff，正常不影响；自定义角色授点者亦受约束）
            vo.setRealname(realnameMasker.mask(vo.getRealname(), vo.getUserId(), cu));
        }
        return list;
    }

    // ------------------------------------------------------------------
    // 训练矩阵
    // ------------------------------------------------------------------

    public TrainingMatrixVO trainingMatrix(Long clazzId, Long trainingId) {
        CurrentUser cu = PermissionService.require(PermKeys.STATS_VIEW, "无权限查看进度看板");
        assertClazzVisible(cu, clazzId);
        assertTrainingVisible(cu, trainingId);

        List<StudentBriefVO> students = statsMapper.studentsOfClazz(clazzId);
        // 阶段55：防御性裁剪（本接口需 stats.view＝staff）
        for (StudentBriefVO s : students) {
            s.setRealname(realnameMasker.mask(s.getRealname(), s.getId(), cu));
        }
        List<ProblemBriefVO> problems = statsMapper.problemsOfTraining(trainingId);
        List<MatrixCellRow> rows = statsMapper.trainingCells(clazzId, trainingId);

        Map<Long, Map<Long, MatrixCellVO>> cells = new LinkedHashMap<>();
        for (MatrixCellRow row : rows) {
            boolean solved = Boolean.TRUE.equals(row.getSolved());
            int attempts = row.getAttempts() == null ? 0 : (int) Math.min(Integer.MAX_VALUE, row.getAttempts());
            cells.computeIfAbsent(row.getUserId(), k -> new LinkedHashMap<>())
                    .put(row.getProblemId(), new MatrixCellVO(solved, attempts));
        }

        TrainingMatrixVO vo = new TrainingMatrixVO();
        vo.setStudents(students);
        vo.setProblems(problems);
        vo.setCells(cells);
        return vo;
    }

    // ------------------------------------------------------------------
    // 学生详情
    // ------------------------------------------------------------------

    public StudentStatsVO studentStats(Long userId) {
        CurrentUser cu = PermissionService.require(PermKeys.STATS_VIEW, "无权限查看进度看板");
        assertStudentVisible(cu, userId);

        User user = userMapper.selectById(userId);
        if (user == null) {
            throw new ResourceNotFoundException("用户不存在: id=" + userId);
        }

        List<RecordListItemVO> recent = new ArrayList<>(statsMapper.recentRecords(userId, RECENT_LIMIT));
        for (RecordListItemVO r : recent) {
            r.setRecordId(r.getId());
        }

        StudentStatsVO vo = new StudentStatsVO();
        vo.setUserId(userId);
        vo.setUsername(user.getUsername());
        // 阶段55：防御性裁剪（本接口需 stats.view＝staff；看学生自己不经过本接口）
        vo.setRealname(realnameMasker.mask(user.getRealname(), user.getId(), cu));
        vo.setRecent(recent);
        vo.setSolvedProblems(statsMapper.solvedProblems(userId));
        List<StuckVO> stuck = statsMapper.stuckProblems(userId);
        vo.setStuck(stuck);
        return vo;
    }

    // ------------------------------------------------------------------
    // 权限辅助
    // ------------------------------------------------------------------

    private void assertClazzVisible(CurrentUser cu, Long clazzId) {
        if (clazzId == null) {
            throw new IllegalArgumentException("clazzId 不能为空");
        }
        Clazz clazz = clazzMapper.selectById(clazzId);
        if (clazz == null || Boolean.TRUE.equals(clazz.getDeleted())) {
            throw new ResourceNotFoundException("班级不存在: id=" + clazzId);
        }
        if (PermissionService.has(cu, PermKeys.CLAZZ_EDIT_ANY)
                && campusScope.withinCampus(cu, clazz.getCampusId(), PermKeys.CLAZZ_EDIT_SCHOOL)) {
            return; // 校区级管理员（本校区）/ 校级管理员（跨校区）
        }
        if (clazz.getOwnerId() != null && clazz.getOwnerId().equals(cu.id())) {
            return; // 班级创建者
        }
        Long c = clazzMemberMapper.selectCount(new LambdaQueryWrapper<ClazzMember>()
                .eq(ClazzMember::getClazzId, clazzId)
                .eq(ClazzMember::getUserId, cu.id())
                .eq(ClazzMember::getRole, 1));
        if (c != null && c > 0) {
            return; // 班内教师
        }
        throw new AccessDeniedException("无权查看该班级的进度");
    }

    private void assertTrainingVisible(CurrentUser cu, Long trainingId) {
        if (trainingId == null) {
            throw new IllegalArgumentException("trainingId 不能为空");
        }
        Training t = trainingMapper.selectById(trainingId);
        if (t == null || Boolean.TRUE.equals(t.getDeleted())) {
            throw new ResourceNotFoundException("训练题单不存在: id=" + trainingId);
        }
        if (PermissionService.has(cu, PermKeys.TRAINING_EDIT_ANY)
                && campusScope.withinCampus(cu, t.getCampusId(), PermKeys.TRAINING_EDIT_SCHOOL)) {
            return; // 校区级 / 校级管理员
        }
        if (Boolean.TRUE.equals(t.getIsPublic())) {
            return; // 全体可见
        }
        if (t.getOwnerId() != null && t.getOwnerId().equals(cu.id())) {
            return; // 自己的题单
        }
        if (t.getClazzId() != null && clazzService.memberClazzIds(cu.id()).contains(t.getClazzId())) {
            return; // 下发到自己所在班级的题单
        }
        throw new AccessDeniedException("无权查看该训练题单的进度");
    }

    private void assertStudentVisible(CurrentUser cu, Long userId) {
        if (userId == null) {
            throw new IllegalArgumentException("userId 不能为空");
        }
        if (PermissionService.has(cu, PermKeys.CLAZZ_EDIT_ANY)
                && campusScope.withinCampus(cu, campusScope.campusIdOf(userId), PermKeys.CLAZZ_EDIT_SCHOOL)) {
            return; // 管理员（限本校区，除非校级）
        }
        if (userId.equals(cu.id())) {
            return; // 本人
        }
        long cnt = statsMapper.countStudentInMyClazz(cu.id(), userId);
        if (cnt == 0) {
            throw new AccessDeniedException("无权查看该学生的进度");
        }
    }

    private static Double rate(Integer acCount, Integer submitCount) {
        int ac = acCount == null ? 0 : acCount;
        int submit = submitCount == null ? 0 : submitCount;
        if (submit <= 0) {
            return 0.0;
        }
        return Math.round(ac * 100.0 / submit) / 100.0;
    }
}
