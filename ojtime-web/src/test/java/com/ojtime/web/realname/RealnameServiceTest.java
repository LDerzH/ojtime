package com.ojtime.web.realname;

import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.clazz.mapper.ClazzMapper;
import com.ojtime.web.clazz.mapper.ClazzMemberMapper;
import com.ojtime.web.grade.GradeService;
import com.ojtime.web.realname.dto.RealnameMeVO;
import com.ojtime.web.realname.dto.RealnameReviewRequest;
import com.ojtime.web.realname.dto.RealnameSubmitRequest;
import com.ojtime.web.record.entity.User;
import com.ojtime.web.record.mapper.UserMapper;
import com.ojtime.web.role.RoleService;
import com.ojtime.web.role.UserRoleService;
import com.ojtime.web.role.mapper.UserRoleMapper;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@link RealnameService} 关键路径测试（阶段49，Mockito，不连数据库）。
 *
 * <p>覆盖：提交（状态守卫 + 换挂「待审组」角色）、审核授权（缺 realname.review → 403）、
 * 审核通过（换挂「已通过」角色）。</p>
 */
class RealnameServiceTest {

    private static final long USER_ID = 7L;
    private static final long UNVERIFIED_ROLE = 101L;
    private static final long PENDING_ROLE = 102L;
    private static final long APPROVED_ROLE = 103L;

    private UserMapper userMapper;
    private ClazzMapper clazzMapper;
    private ClazzMemberMapper clazzMemberMapper;
    private UserRoleMapper userRoleMapper;
    private UserRoleService userRoleService;
    private RoleService roleService;
    private RealnameSettings realnameSettings;
    private GradeService gradeService;
    private com.ojtime.web.clazz.CampusScope campusScope;
    private RealnameService service;

    @BeforeEach
    void setUp() {
        // 单测无 Spring 容器：手动初始化实体表信息，否则 LambdaXxxWrapper 的列解析不可用
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), User.class);

        userMapper = mock(UserMapper.class);
        clazzMapper = mock(ClazzMapper.class);
        clazzMemberMapper = mock(ClazzMemberMapper.class);
        userRoleMapper = mock(UserRoleMapper.class);
        userRoleService = mock(UserRoleService.class);
        roleService = mock(RoleService.class);
        realnameSettings = mock(RealnameSettings.class);
        gradeService = mock(GradeService.class);
        campusScope = mock(com.ojtime.web.clazz.CampusScope.class);
        lenient().when(campusScope.campusIdOf(any(CurrentUser.class))).thenReturn(1L);
        service = new RealnameService(userMapper, clazzMapper, clazzMemberMapper,
                userRoleMapper, userRoleService, roleService, realnameSettings, gradeService,
                mock(com.ojtime.web.moderation.AccountReviewHistory.class),
                campusScope,
                mock(com.ojtime.web.clazz.TeachingScope.class),
                mock(com.ojtime.web.forcenotice.ForceNoticeService.class));

        // 通用宽松桩
        lenient().when(clazzMemberMapper.selectList(any())).thenReturn(List.of());
        lenient().when(clazzMemberMapper.selectCount(any())).thenReturn(0L);
        lenient().when(userMapper.update(any(), any())).thenReturn(1);
        lenient().when(realnameSettings.statusRoleIds())
                .thenReturn(List.of(UNVERIFIED_ROLE, PENDING_ROLE, APPROVED_ROLE));
        lenient().when(realnameSettings.roleIdForStatus(RealnameStatus.PENDING)).thenReturn(PENDING_ROLE);
        lenient().when(realnameSettings.roleIdForStatus(RealnameStatus.APPROVED)).thenReturn(APPROVED_ROLE);
        lenient().when(realnameSettings.roleIdForStatus(RealnameStatus.REJECTED)).thenReturn(UNVERIFIED_ROLE);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private void login(CurrentUser cu) {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(cu, null, List.of()));
    }

    private static User user(int realnameStatus) {
        User u = new User();
        u.setCampusId(1L);
        u.setId(USER_ID);
        u.setUsername("stu");
        u.setRealnameStatus(realnameStatus);
        return u;
    }

    // ------------------------------------------------------------------

    @Test
    void 提交实名_成功_换挂待审组角色() {
        login(new CurrentUser(USER_ID, "stu", 0, 0, Set.of()));
        when(userMapper.selectById(USER_ID)).thenReturn(user(RealnameStatus.UNSUBMITTED), user(RealnameStatus.PENDING));
        when(gradeService.requireEnabledId(5L)).thenReturn(5L);
        lenient().when(gradeService.campusIdOf(5L)).thenReturn(1L);

        RealnameSubmitRequest req = new RealnameSubmitRequest();
        req.setRealname("张三");
        req.setGradeId(5L);

        RealnameMeVO vo = service.submit(req);

        assertEquals(RealnameStatus.PENDING, vo.getStatus());
        // 三个状态角色都被摘除
        verify(userRoleMapper, times(3)).delete(any());
        // 换挂「待审组」
        verify(userRoleService).assignRole(USER_ID, PENDING_ROLE);
    }

    @Test
    void 提交实名_待审中再次提交_拒绝() {
        login(new CurrentUser(USER_ID, "stu", 0, 0, Set.of()));
        when(userMapper.selectById(USER_ID)).thenReturn(user(RealnameStatus.PENDING));

        RealnameSubmitRequest req = new RealnameSubmitRequest();
        req.setRealname("张三");
        req.setGradeId(5L);

        assertThrows(IllegalArgumentException.class, () -> service.submit(req));
        verify(userMapper, never()).update(any(), any());
    }

    @Test
    void 提交实名_已通过再次提交_拒绝() {
        login(new CurrentUser(USER_ID, "stu", 0, 0, Set.of()));
        when(userMapper.selectById(USER_ID)).thenReturn(user(RealnameStatus.APPROVED));

        RealnameSubmitRequest req = new RealnameSubmitRequest();
        req.setRealname("张三");
        req.setGradeId(5L);

        assertThrows(IllegalArgumentException.class, () -> service.submit(req));
    }

    @Test
    void 代实名_跨校区_拒绝写入() {
        login(new CurrentUser(99L, "teacher", 0, 0, Set.of(PermKeys.REALNAME_REVIEW)));
        User target = user(RealnameStatus.UNSUBMITTED);
        target.setCampusId(2L);
        when(userMapper.selectOne(any())).thenReturn(target);

        assertThrows(AccessDeniedException.class,
                () -> service.fill(USER_ID, new RealnameReviewRequest()));
        verify(userMapper, never()).update(any(), any());
    }

    @Test
    void 审核列表_无realname_review权限_403() {
        login(new CurrentUser(USER_ID, "stu", 0, 0, Set.of()));
        assertThrows(AccessDeniedException.class, () -> service.pending(1, 20, null));
    }

    @Test
    void 审核通过_成功_换挂已通过角色() {
        // 审核人持有 realname.review
        login(new CurrentUser(99L, "teacher", 0, 0, Set.of(PermKeys.REALNAME_REVIEW, PermKeys.CLAZZ_EDIT_ANY)));
        when(userMapper.selectOne(any())).thenReturn(user(RealnameStatus.PENDING));
        when(userMapper.selectById(USER_ID)).thenReturn(user(RealnameStatus.APPROVED));

        RealnameMeVO vo = service.approve(USER_ID, new RealnameReviewRequest());

        assertEquals(RealnameStatus.APPROVED, vo.getStatus());
        verify(userRoleService).assignRole(USER_ID, APPROVED_ROLE);
    }

    @Test
    void 审核通过_目标不在待审_拒绝() {
        login(new CurrentUser(99L, "teacher", 0, 0, Set.of(PermKeys.REALNAME_REVIEW, PermKeys.CLAZZ_EDIT_ANY)));
        when(userMapper.selectOne(any())).thenReturn(user(RealnameStatus.UNSUBMITTED));

        assertThrows(IllegalArgumentException.class,
                () -> service.approve(USER_ID, new RealnameReviewRequest()));
    }

    @Test
    void 审核拒绝_换挂未实名组角色() {
        login(new CurrentUser(99L, "teacher", 0, 0, Set.of(PermKeys.REALNAME_REVIEW, PermKeys.CLAZZ_EDIT_ANY)));
        when(userMapper.selectOne(any())).thenReturn(user(RealnameStatus.PENDING));
        when(userMapper.selectById(USER_ID)).thenReturn(user(RealnameStatus.REJECTED));

        RealnameReviewRequest req = new RealnameReviewRequest();
        req.setReason("姓名与证件不符");
        RealnameMeVO vo = service.reject(USER_ID, req);

        assertEquals(RealnameStatus.REJECTED, vo.getStatus());
        verify(userRoleService).assignRole(USER_ID, UNVERIFIED_ROLE);
    }

    @Test
    void 新建用户默认角色_优先未实名组() {
        when(realnameSettings.roleIdForStatus(RealnameStatus.UNSUBMITTED)).thenReturn(UNVERIFIED_ROLE);
        assertEquals(UNVERIFIED_ROLE, service.defaultRoleIdForNewUser());
    }

    @Test
    void 新建用户默认角色_未配置时回退内置学生() {
        when(realnameSettings.roleIdForStatus(RealnameStatus.UNSUBMITTED)).thenReturn(null);
        when(roleService.findRoleIdByName("学生")).thenReturn(200L);
        assertEquals(200L, service.defaultRoleIdForNewUser());
    }

    @Test
    void 豁免判定_持有user_manage即豁免() {
        CurrentUser admin = new CurrentUser(1L, "admin", 100, 0, Set.of(PermKeys.USER_MANAGE));
        assertTrue(service.isExempt(admin));
        CurrentUser plain = new CurrentUser(2L, "stu", 0, 0, Set.of());
        assertFalse(service.isExempt(plain));
    }

    @Test
    void 豁免判定_站点所有者即豁免() {
        CurrentUser owner = new CurrentUser(3L, "LDerzH", 100, 0, Set.of());
        // 阶段194：豁免判定从 isOwner 扩展为 isProtected（owner + system）
        when(roleService.isProtected(3L)).thenReturn(true);
        assertTrue(service.isExempt(owner));
    }

    @Test
    void realnameStatusOf_返回当前状态() {
        when(userMapper.selectById(USER_ID)).thenReturn(user(RealnameStatus.PENDING));
        assertEquals(RealnameStatus.PENDING, service.realnameStatusOf(USER_ID));
        // 用户不存在 → 未提交
        assertEquals(RealnameStatus.UNSUBMITTED, service.realnameStatusOf(999L));
        assertEquals(RealnameStatus.UNSUBMITTED, service.realnameStatusOf(null));
    }

    @Test
    void 新建用户_实名加年级_视为已实名挂通过角色() {
        boolean approved = service.assignInitialRealname(USER_ID, "张三", 5L, 9L);
        assertTrue(approved);
        verify(userMapper).update(any(), any());
        // 审核成员关系（clazzId 非空）—— addMembershipQuietly 会先查后插
        verify(clazzMemberMapper).insert(any(com.ojtime.web.clazz.entity.ClazzMember.class));
        verify(userRoleService).assignRole(USER_ID, APPROVED_ROLE);
    }

    @Test
    void 新建用户_无实名_挂未实名组角色() {
        when(realnameSettings.roleIdForStatus(RealnameStatus.UNSUBMITTED)).thenReturn(UNVERIFIED_ROLE);
        boolean approved = service.assignInitialRealname(USER_ID, null, null, null);
        assertFalse(approved);
        verify(userRoleService).assignRole(USER_ID, UNVERIFIED_ROLE);
    }

    @Test
    void 新建用户_有实名但无年级_不视为已实名() {
        when(realnameSettings.roleIdForStatus(RealnameStatus.UNSUBMITTED)).thenReturn(UNVERIFIED_ROLE);
        boolean approved = service.assignInitialRealname(USER_ID, "张三", null, null);
        assertFalse(approved);
        verify(userRoleService).assignRole(USER_ID, UNVERIFIED_ROLE);
    }
}
