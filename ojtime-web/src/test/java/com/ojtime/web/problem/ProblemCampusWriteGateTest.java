package com.ojtime.web.problem;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.ojtime.web.antiai.service.AntiAiService;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.OwnerRegistry;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.RealnameMasker;
import com.ojtime.web.judge.ObjectiveSupport;
import com.ojtime.web.clazz.CampusScope;
import com.ojtime.web.clazz.mapper.ClazzMemberMapper;
import com.ojtime.web.contest.OiContestGuard;
import com.ojtime.web.contest.mapper.ContestClazzMapper;
import com.ojtime.web.contest.mapper.ContestMapper;
import com.ojtime.web.contest.mapper.ContestParticipantMapper;
import com.ojtime.web.contest.mapper.ContestProblemMapper;
import com.ojtime.web.problem.entity.Problem;
import com.ojtime.web.problem.mapper.ProblemMapper;
import com.ojtime.web.problem.mapper.ProblemTagRefMapper;
import com.ojtime.web.taglib.mapper.TagMapper;
import com.ojtime.web.record.entity.User;
import com.ojtime.web.record.mapper.RecordMapper;
import com.ojtime.web.record.mapper.UserMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 题目写权限闸门（多校区 R7）测试。
 *
 * <p>背景：写入口此前写死 {@code problem.edit.own}，只挂「校区题库维护」角色
 * （仅 {@code problem.edit.campus}）的老师过不了闸门；现放宽为 own / campus / any 任一，
 * 具体能写哪道题仍由 {@code assertCanWrite} 按校区 / owner 判定。</p>
 */
class ProblemCampusWriteGateTest {

    private static final long PROBLEM_ID = 1954L;
    private static final long CAMPUS_A = 1L;
    private static final long CAMPUS_B = 2L;

    private ProblemMapper problemMapper;
    private ContestProblemMapper contestProblemMapper;
    private CampusScope campusScope;
    private ProblemService service;
    private Problem problem;

    @BeforeAll
    static void initMpTableInfo() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, Problem.class);
        TableInfoHelper.initTableInfo(assistant, User.class);
    }

    @BeforeEach
    void setUp() {
        problemMapper = mock(ProblemMapper.class);
        contestProblemMapper = mock(ContestProblemMapper.class);
        campusScope = mock(CampusScope.class);
        service = new ProblemService(
                problemMapper,
                mock(TagMapper.class),
                mock(ProblemTagRefMapper.class),
                mock(ObjectiveSupport.class),
                mock(RecordMapper.class),
                mock(UserMapper.class),
                mock(RealnameMasker.class),
                mock(ProblemDataStorageService.class),
                contestProblemMapper,
                mock(ContestMapper.class),
                mock(ContestParticipantMapper.class),
                mock(ContestClazzMapper.class),
                mock(ClazzMemberMapper.class),
                mock(AntiAiService.class),
                mock(OiContestGuard.class),
                campusScope);

        problem = new Problem();
        problem.setId(PROBLEM_ID);
        problem.setPid("T0372");
        problem.setTitle("挑选物品");
        problem.setOwnerId(2L);          // 站长出的题，不是被测试老师自己的题
        problem.setCampusId(CAMPUS_A);
        problem.setType("normal");
        problem.setDeleted(false);
        problem.setIsPublic(true);
        when(problemMapper.selectById(PROBLEM_ID)).thenReturn(problem);
        when(campusScope.campusIdOf(any(CurrentUser.class))).thenReturn(CAMPUS_A);
        when(campusScope.withinCampus(any(CurrentUser.class), any(), any())).thenAnswer(inv -> {
            CurrentUser cu = inv.getArgument(0);
            Long target = inv.getArgument(1);
            String schoolPermKey = inv.getArgument(2);
            if (cu != null && (OwnerRegistry.isOwnerUsername(cu.username())
                    || OwnerRegistry.isSystemUsername(cu.username()))) {
                return true;
            }
            if (schoolPermKey != null && cu != null && cu.hasPermission(schoolPermKey)) {
                return true;
            }
            Long own = campusScope.campusIdOf(cu);
            return own != null && own.equals(target);
        });
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private static void login(String username, Set<String> perms) {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(
                        new CurrentUser(3L, username, 10, 0, perms), null, List.of()));
    }

    // ------------------------------------------------------------------
    // 编辑类闸门：own / campus / any 任一即可
    // ------------------------------------------------------------------

    @Test
    void 校区级仅持_edit_campus_可写本校区题目() {
        login("fcm", Set.of(PermKeys.PROBLEM_EDIT_CAMPUS));

        Problem got = service.requireWritable(PROBLEM_ID, PermKeys.PROBLEM_EDIT_OWN);

        assertEquals(PROBLEM_ID, got.getId());
    }

    @Test
    void 校区级_edit_campus_跨校区仍被拒() {
        login("fcm", Set.of(PermKeys.PROBLEM_EDIT_CAMPUS));
        when(campusScope.campusIdOf(any(CurrentUser.class))).thenReturn(CAMPUS_B);

        assertThrows(AccessDeniedException.class,
                () -> service.requireWritable(PROBLEM_ID, PermKeys.PROBLEM_EDIT_OWN));
    }

    @Test
    void 仅持_edit_own_非本题主人被拒() {
        login("t9", Set.of(PermKeys.PROBLEM_EDIT_OWN));

        assertThrows(AccessDeniedException.class,
                () -> service.requireWritable(PROBLEM_ID, PermKeys.PROBLEM_EDIT_OWN));
    }

    @Test
    void 无任何编辑点_闸门直接403() {
        login("stu", Set.of());

        assertThrows(AccessDeniedException.class,
                () -> service.requireWritable(PROBLEM_ID, PermKeys.PROBLEM_EDIT_OWN));
    }

    @Test
    void 数据类闸门仍需_problem_data_本身() {
        // 只有 problem.edit.campus，没有 problem.data → 不能改测试数据
        login("fcm", Set.of(PermKeys.PROBLEM_EDIT_CAMPUS));

        assertThrows(AccessDeniedException.class,
                () -> service.requireWritable(PROBLEM_ID, PermKeys.PROBLEM_DATA));
    }

    @Test
    void 学生数据协作_可写本校区公开题测试数据() {
        login("stu_data", Set.of(PermKeys.PROBLEM_DATA_CAMPUS));

        Problem got = service.requireWritable(PROBLEM_ID, PermKeys.PROBLEM_DATA);

        assertEquals(PROBLEM_ID, got.getId());
    }

    @Test
    void 学生数据协作_可写本人本校区草稿测试数据() {
        problem.setIsPublic(false);
        problem.setOwnerId(3L);
        login("stu_data", Set.of(PermKeys.PROBLEM_DATA_CAMPUS));

        Problem got = service.requireWritable(PROBLEM_ID, PermKeys.PROBLEM_DATA);

        assertEquals(PROBLEM_ID, got.getId());
    }

    @Test
    void 学生数据协作_跨校区被拒() {
        login("stu_data", Set.of(PermKeys.PROBLEM_DATA_CAMPUS));
        when(campusScope.campusIdOf(any(CurrentUser.class))).thenReturn(CAMPUS_B);

        assertThrows(AccessDeniedException.class,
                () -> service.requireWritable(PROBLEM_ID, PermKeys.PROBLEM_DATA));
    }

    @Test
    void 学生数据协作_进行中比赛题被拒() {
        login("stu_data", Set.of(PermKeys.PROBLEM_DATA_CAMPUS));
        when(contestProblemMapper.exists(any())).thenReturn(true);

        assertThrows(AccessDeniedException.class,
                () -> service.requireWritable(PROBLEM_ID, PermKeys.PROBLEM_DATA));
    }

    @Test
    void 学生数据协作_不可越权修改题面() {
        login("stu_data", Set.of(PermKeys.PROBLEM_DATA_CAMPUS));

        assertThrows(AccessDeniedException.class,
                () -> service.requireWritable(PROBLEM_ID, PermKeys.PROBLEM_EDIT_OWN));
    }

    // ------------------------------------------------------------------
    // 测试数据下载按校区隔离（仅禁止跨校区下载，跨校区查看/预览保留）
    // ------------------------------------------------------------------

    @Test
    void 本校区普通教师_可查看并下载测试数据() {
        login("teacher_a", Set.of(PermKeys.PROBLEM_VIEW_STAFF));

        service.requireDataReadable(PROBLEM_ID);
        service.requireDataDownloadable(PROBLEM_ID);
    }

    @Test
    void 跨校区普通教师_可查看预览但禁止下载测试数据() {
        login("teacher_b", Set.of(PermKeys.PROBLEM_VIEW_STAFF));
        when(campusScope.campusIdOf(any(CurrentUser.class))).thenReturn(CAMPUS_B);

        service.requireDataReadable(PROBLEM_ID);
        assertThrows(AccessDeniedException.class,
                () -> service.requireDataDownloadable(PROBLEM_ID));
    }

    @Test
    void 校级管理员_可跨校区下载测试数据() {
        login("school_admin", Set.of(PermKeys.PROBLEM_VIEW_STAFF, PermKeys.PROBLEM_VIEW_SCHOOL));
        when(campusScope.campusIdOf(any(CurrentUser.class))).thenReturn(CAMPUS_B);

        service.requireDataDownloadable(PROBLEM_ID);
    }

    @Test
    void 学生数据协作_下载测试数据同样按校区隔离() {
        login("stu_data", Set.of(PermKeys.PROBLEM_DATA_CAMPUS));
        service.requireDataDownloadable(PROBLEM_ID);

        when(campusScope.campusIdOf(any(CurrentUser.class))).thenReturn(CAMPUS_B);
        assertThrows(AccessDeniedException.class,
                () -> service.requireDataDownloadable(PROBLEM_ID));
    }
}
