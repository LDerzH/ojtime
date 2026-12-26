package com.ojtime.web.admin;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.ojtime.web.admin.dto.AdminUserUpdateRequest;
import com.ojtime.web.admin.dto.AdminUserVO;
import com.ojtime.web.ai.mapper.AiCreditBalanceMapper;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.UserStatusCache;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.badge.mapper.UserBadgeMapper;
import com.ojtime.web.campus.CampusService;
import com.ojtime.web.clazz.CampusScope;
import com.ojtime.web.clazz.ClazzService;
import com.ojtime.web.clazz.entity.ClazzMember;
import com.ojtime.web.clazz.mapper.ClazzMapper;
import com.ojtime.web.clazz.mapper.ClazzMemberMapper;
import com.ojtime.web.coin.mapper.CheckinRecordMapper;
import com.ojtime.web.grade.GradeService;
import com.ojtime.web.record.entity.User;
import com.ojtime.web.record.mapper.RecordMapper;
import com.ojtime.web.record.mapper.UserMapper;
import com.ojtime.web.realname.RealnameService;
import com.ojtime.web.role.RoleService;
import com.ojtime.web.role.dto.UserRolesVO;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 名册「改校区」（多校区 R7）测试：{@code AdminUserService.update} 的 campusId / clearPlacement 行为。
 *
 * <p>覆盖：默认清空年级/班级、可选保留（须同校区）、跨校区需校级权限、
 * 名下有教学班的老师也允许改校区、未传 campusId 时行为不变。</p>
 */
class AdminUserCampusUpdateTest {

    private static final long TARGET_ID = 7L;
    private static final long OLD_CAMPUS = 1L;
    private static final long NEW_CAMPUS = 2L;
    private static final long OLD_GRADE_ID = 100L;

    private UserMapper userMapper;
    private ClazzMapper clazzMapper;
    private ClazzMemberMapper clazzMemberMapper;
    private RoleService roleService;
    private GradeService gradeService;
    private ClazzService clazzService;
    private CampusScope campusScope;
    private CampusService campusService;
    private AdminUserService service;
    private User user;

    @BeforeAll
    static void initMpTableInfo() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, User.class);
    }

    @BeforeEach
    void setUp() {
        userMapper = mock(UserMapper.class);
        clazzMapper = mock(ClazzMapper.class);
        clazzMemberMapper = mock(ClazzMemberMapper.class);
        roleService = mock(RoleService.class);
        gradeService = mock(GradeService.class);
        clazzService = mock(ClazzService.class);
        campusScope = mock(CampusScope.class);
        campusService = mock(CampusService.class);

        service = new AdminUserService(
                userMapper, clazzMapper, clazzMemberMapper, roleService,
                mock(PasswordEncoder.class), mock(UserStatusCache.class), mock(RealnameService.class),
                gradeService, clazzService, mock(RecordMapper.class), mock(CheckinRecordMapper.class),
                mock(AiCreditBalanceMapper.class), mock(UserBadgeMapper.class), campusScope, campusService);

        user = new User();
        user.setId(TARGET_ID);
        user.setUsername("stu7");
        user.setCampusId(OLD_CAMPUS);
        user.setGradeId(OLD_GRADE_ID);
        user.setGrade("初一");
        user.setStatus(0);

        when(userMapper.selectById(TARGET_ID)).thenReturn(user);
        when(roleService.staffUserIds()).thenReturn(Set.of());
        when(roleService.isProtectedUser(any())).thenReturn(false);
        UserRolesVO roles = new UserRolesVO();
        roles.setRoles(List.of());
        when(roleService.getUserRoles(TARGET_ID)).thenReturn(roles);
        when(campusScope.withinCampus(any(), any(), any())).thenReturn(true);
        when(campusScope.resolveForWrite(any(), any(), any())).thenReturn(NEW_CAMPUS);
        when(campusService.requireEnabledId(NEW_CAMPUS)).thenReturn(NEW_CAMPUS);
        when(campusService.requireEnabledId(OLD_CAMPUS)).thenReturn(OLD_CAMPUS);
        when(campusService.nameOf(OLD_CAMPUS)).thenReturn("河间校区");
        when(campusService.nameOf(NEW_CAMPUS)).thenReturn("安平校区");
        when(clazzMapper.selectCount(any())).thenReturn(0L);
        when(clazzMemberMapper.selectList(any())).thenReturn(List.of());
        when(gradeService.campusIdOf(OLD_GRADE_ID)).thenReturn(OLD_CAMPUS);

        login(new CurrentUser(2L, "LDerzH", 100, 0,
                Set.of(PermKeys.USER_MANAGE, PermKeys.USER_MANAGE_SCHOOL, PermKeys.USER_VIEW)));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private static void login(CurrentUser cu) {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(cu, null, List.of()));
    }

    /** 抓 update(null, wrapper) 的 SET 片段（用于断言写没写校区 / 年级列）。 */
    @SuppressWarnings("unchecked")
    private String capturedSetSql() {
        ArgumentCaptor<Wrapper<User>> cap = ArgumentCaptor.forClass(Wrapper.class);
        verify(userMapper).update(any(), cap.capture());
        LambdaUpdateWrapper<User> uw = (LambdaUpdateWrapper<User>) cap.getValue();
        return String.valueOf(uw.getSqlSet());
    }

    // ------------------------------------------------------------------
    // 改校区
    // ------------------------------------------------------------------

    @Test
    void 改校区_默认清空年级与班级() {
        AdminUserUpdateRequest req = new AdminUserUpdateRequest();
        req.setCampusId(NEW_CAMPUS);

        AdminUserVO vo = service.update(TARGET_ID, req);

        verify(campusService).requireEnabledId(NEW_CAMPUS);
        verify(campusScope).resolveForWrite(any(), eq(NEW_CAMPUS), eq(PermKeys.USER_MANAGE_SCHOOL));
        // 默认清空：年级列进 SET，且学生的班被清空
        String set = capturedSetSql();
        assertTrue(set.contains("campus_id"), set);
        assertTrue(set.contains("grade_id"), set);
        assertTrue(set.contains("grade="), set);
        verify(clazzService).reassignStudentClazz(TARGET_ID, null);
        assertEquals("河间校区", vo.getCampusName());
    }

    @Test
    void 改校区_选择不清空且原年级属旧校区_报错() {
        AdminUserUpdateRequest req = new AdminUserUpdateRequest();
        req.setCampusId(NEW_CAMPUS);
        req.setClearPlacement(false);

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> service.update(TARGET_ID, req));
        assertTrue(ex.getMessage().contains("同时清空年级/班级"), ex.getMessage());
        verify(userMapper, never()).update(any(), any());
        verify(clazzService, never()).reassignStudentClazz(any(), any());
    }

    @Test
    void 改校区_选择不清空_年级与班都在目标校区_成功() {
        when(gradeService.campusIdOf(OLD_GRADE_ID)).thenReturn(NEW_CAMPUS);
        when(clazzMemberMapper.selectList(any())).thenReturn(List.<ClazzMember>of());
        AdminUserUpdateRequest req = new AdminUserUpdateRequest();
        req.setCampusId(NEW_CAMPUS);
        req.setClearPlacement(false);

        service.update(TARGET_ID, req);

        String set = capturedSetSql();
        assertTrue(set.contains("campus_id"), set);
        assertFalse(set.contains("grade_id"), set);
        verify(clazzService, never()).reassignStudentClazz(any(), any());
    }

    @Test
    void 改校区_所在班属旧校区且选择不清空_报错() {
        when(gradeService.campusIdOf(OLD_GRADE_ID)).thenReturn(NEW_CAMPUS);
        ClazzMember m = new ClazzMember();
        m.setClazzId(50L);
        m.setUserId(TARGET_ID);
        when(clazzMemberMapper.selectList(any())).thenReturn(List.of(m));
        when(clazzMapper.selectCount(any())).thenReturn(1L); // 该用户所在班不在目标校区
        AdminUserUpdateRequest req = new AdminUserUpdateRequest();
        req.setCampusId(NEW_CAMPUS);
        req.setClearPlacement(false);

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> service.update(TARGET_ID, req));
        assertTrue(ex.getMessage().contains("所在的班级不属于目标校区"), ex.getMessage());
    }

    @Test
    void 改校区_校区级管理员跨校区_403() {
        login(new CurrentUser(9L, "t9", 10, 0, Set.of(PermKeys.USER_MANAGE)));
        when(campusScope.resolveForWrite(any(), eq(NEW_CAMPUS), eq(PermKeys.USER_MANAGE_SCHOOL)))
                .thenThrow(new AccessDeniedException("无权操作其他校区的数据"));

        AdminUserUpdateRequest req = new AdminUserUpdateRequest();
        req.setCampusId(NEW_CAMPUS);

        assertThrows(AccessDeniedException.class, () -> service.update(TARGET_ID, req));
        verify(userMapper, never()).update(any(), any());
    }

    @Test
    void 改校区_名下还有教学班_也允许() {
        // 站长口径：带班的老师也能直接改校区（班留在原校区，不拦截）
        when(clazzMapper.selectCount(any())).thenReturn(2L);

        AdminUserUpdateRequest req = new AdminUserUpdateRequest();
        req.setCampusId(NEW_CAMPUS);

        service.update(TARGET_ID, req);

        assertTrue(capturedSetSql().contains("campus_id"));
    }

    @Test
    void 改校区_同校区_不触发任何校区分支() {
        AdminUserUpdateRequest req = new AdminUserUpdateRequest();
        req.setCampusId(OLD_CAMPUS);
        req.setRealname("张三");

        service.update(TARGET_ID, req);

        verify(campusScope, never()).resolveForWrite(any(), any(), any());
        verify(clazzService, never()).reassignStudentClazz(any(), any());
        String set = capturedSetSql();
        assertFalse(set.contains("campus_id"), set);
        assertFalse(set.contains("grade_id"), set);
    }

    @Test
    void 未传校区_行为不变() {
        AdminUserUpdateRequest req = new AdminUserUpdateRequest();
        req.setRealname("李四");

        service.update(TARGET_ID, req);

        verify(campusService, never()).requireEnabledId(any());
        verify(clazzService, never()).reassignStudentClazz(any(), any());
        assertFalse(capturedSetSql().contains("campus_id"));
    }
}
