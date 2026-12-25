package com.ojtime.web.grade;

import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.clazz.mapper.ClazzMapper;
import com.ojtime.web.grade.dto.GradeUpsertRequest;
import com.ojtime.web.grade.dto.GradeVO;
import com.ojtime.web.grade.entity.Grade;
import com.ojtime.web.grade.mapper.GradeMapper;
import com.ojtime.web.record.mapper.UserMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@link GradeService} 关键路径测试（阶段49，Mockito）。
 */
class GradeServiceTest {

    private GradeMapper gradeMapper;
    private UserMapper userMapper;
    private ClazzMapper clazzMapper;
    private com.ojtime.web.clazz.CampusScope campusScope;
    private com.ojtime.web.campus.CampusService campusService;
    private GradeService service;

    @BeforeEach
    void setUp() {
        gradeMapper = mock(GradeMapper.class);
        userMapper = mock(UserMapper.class);
        clazzMapper = mock(ClazzMapper.class);
        campusScope = mock(com.ojtime.web.clazz.CampusScope.class);
        campusService = mock(com.ojtime.web.campus.CampusService.class);
        org.mockito.Mockito.lenient().when(campusScope.campusIdOf(org.mockito.ArgumentMatchers.any(CurrentUser.class))).thenReturn(1L);
        org.mockito.Mockito.lenient().when(campusService.requireEnabledId(org.mockito.ArgumentMatchers.anyLong())).thenReturn(1L);
        service = new GradeService(gradeMapper, userMapper, clazzMapper, campusScope, campusService);
        login(admin());
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private static CurrentUser admin() {
        return new CurrentUser(1L, "admin", 100, 0, Set.of(PermKeys.GRADE_MANAGE));
    }

    private static void login(CurrentUser cu) {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(cu, null, List.of()));
    }

    @Test
    void 新建年级_成功() {
        when(gradeMapper.selectCount(any())).thenReturn(0L);
        GradeUpsertRequest req = new GradeUpsertRequest();
        req.setName("初一");
        req.setSort(10);

        GradeVO vo = service.create(req);

        assertEquals("初一", vo.getName());
        assertEquals(10, vo.getSort());
        verify(gradeMapper).insert(any(Grade.class));
    }

    @Test
    void 新建年级_重名_拒绝() {
        when(gradeMapper.selectCount(any())).thenReturn(1L);
        GradeUpsertRequest req = new GradeUpsertRequest();
        req.setName("初一");

        assertThrows(IllegalArgumentException.class, () -> service.create(req));
        verify(gradeMapper, never()).insert(any(Grade.class));
    }

    @Test
    void 新建年级_无grade_manage权限_403() {
        login(new CurrentUser(2L, "stu", 0, 0, Set.of()));
        GradeUpsertRequest req = new GradeUpsertRequest();
        req.setName("初一");
        assertThrows(AccessDeniedException.class, () -> service.create(req));
    }

    @Test
    void 删除年级_被用户引用_拒绝() {
        Grade g = new Grade();
        g.setId(5L);
        g.setName("初一");
        g.setCampusId(1L);
        when(gradeMapper.selectById(5L)).thenReturn(g);
        when(userMapper.selectCount(any())).thenReturn(3L);
        when(clazzMapper.selectCount(any())).thenReturn(0L);

        assertThrows(IllegalArgumentException.class, () -> service.delete(5L));
        verify(gradeMapper, never()).deleteById(org.mockito.ArgumentMatchers.<java.io.Serializable>any());
    }

    @Test
    void 删除年级_无引用_成功() {
        Grade g = new Grade();
        g.setId(5L);
        g.setName("初一");
        g.setCampusId(1L);
        when(gradeMapper.selectById(5L)).thenReturn(g);
        when(userMapper.selectCount(any())).thenReturn(0L);
        when(clazzMapper.selectCount(any())).thenReturn(0L);

        service.delete(5L);

        verify(gradeMapper).deleteById(5L);
    }

    @Test
    void requireEnabledId_null返回null() {
        assertNull(service.requireEnabledId(null));
    }

    @Test
    void requireEnabledId_停用年级_拒绝() {
        Grade g = new Grade();
        g.setId(9L);
        g.setName("初二");
        g.setEnabled(false);
        when(gradeMapper.selectById(9L)).thenReturn(g);

        assertThrows(IllegalArgumentException.class, () -> service.requireEnabledId(9L));
    }

    @Test
    void requireEnabledId_启用年级_返回id() {
        Grade g = new Grade();
        g.setId(9L);
        g.setName("初二");
        g.setEnabled(true);
        when(gradeMapper.selectById(9L)).thenReturn(g);

        assertEquals(9L, service.requireEnabledId(9L));
    }

    @Test
    void findEnabledIdByName_空或空串返回null() {
        assertNull(service.findEnabledIdByName(null));
        assertNull(service.findEnabledIdByName("   "));
    }

    @Test
    void findEnabledIdByName_匹配到启用年级_返回id() {
        Grade g = new Grade();
        g.setId(7L);
        g.setName("高一");
        g.setEnabled(true);
        when(gradeMapper.selectOne(any())).thenReturn(g);

        assertEquals(7L, service.findEnabledIdByName(" 高一 "));
    }

    @Test
    void findEnabledIdByName_匹配不上_返回null() {
        when(gradeMapper.selectOne(any())).thenReturn(null);
        assertNull(service.findEnabledIdByName("不存在的年级"));
    }
}
