package com.ojtime.web.clazz;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.RealnameMasker;
import com.ojtime.web.campus.CampusService;
import com.ojtime.web.clazz.entity.Clazz;
import com.ojtime.web.clazz.entity.ClazzMember;
import com.ojtime.web.clazz.mapper.ClassScheduleMapper;
import com.ojtime.web.clazz.mapper.ClazzMapper;
import com.ojtime.web.clazz.mapper.ClazzMemberMapper;
import com.ojtime.web.common.ResourceNotFoundException;
import com.ojtime.web.grade.GradeService;
import com.ojtime.web.record.entity.User;
import com.ojtime.web.record.mapper.UserMapper;
import com.ojtime.web.role.UserRoleService;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ClazzCultureClassTest {

    private ClazzMapper clazzMapper;
    private ClazzMemberMapper clazzMemberMapper;
    private UserMapper userMapper;
    private UserRoleService userRoleService;
    private ClazzService service;

    @BeforeEach
    void setUp() {
        var config = new MybatisConfiguration();
        var assistant = new MapperBuilderAssistant(config, "");
        TableInfoHelper.initTableInfo(assistant, User.class);
        TableInfoHelper.initTableInfo(assistant, Clazz.class);
        TableInfoHelper.initTableInfo(assistant, ClazzMember.class);

        clazzMapper = mock(ClazzMapper.class);
        clazzMemberMapper = mock(ClazzMemberMapper.class);
        userMapper = mock(UserMapper.class);
        userRoleService = mock(UserRoleService.class);
        service = new ClazzService(
                mock(RealnameMasker.class), clazzMapper, clazzMemberMapper, userMapper,
                mock(GradeService.class), userRoleService, mock(ClazzFeatureService.class),
                mock(ClassScheduleMapper.class), mock(CampusScope.class), mock(CampusService.class));

        CurrentUser teacher = new CurrentUser(10L, "teacher", 10, 0,
                Set.of(PermKeys.CLAZZ_MEMBER, PermKeys.CLAZZ_EDIT_OWN));
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(teacher, null, List.of()));

        Clazz clazz = new Clazz();
        clazz.setId(1L);
        clazz.setName("高一A班");
        clazz.setOwnerId(10L);
        clazz.setCampusId(1L);
        clazz.setDeleted(false);
        lenient().when(clazzMapper.selectById(1L)).thenReturn(clazz);
        lenient().when(userRoleService.staffUserIds()).thenReturn(Set.of(10L));
        lenient().when(userMapper.update(any(), any())).thenReturn(1);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void updateRejectsNonMemberAndStaffAndNormalizesValue() {
        when(clazzMemberMapper.selectCount(any())).thenReturn(0L);
        assertThrows(ResourceNotFoundException.class,
                () -> service.updateMemberCultureClass(1L, 99L, "高一1班"));

        when(clazzMemberMapper.selectCount(any())).thenReturn(1L);
        assertThrows(IllegalArgumentException.class,
                () -> service.updateMemberCultureClass(1L, 10L, "高一1班"));

        User stu = user(20L, "stu20", "张三", "高一1班");
        when(userMapper.selectById(20L)).thenReturn(stu);
        var updated = service.updateMemberCultureClass(1L, 20L, " 高一3班 ");
        assertEquals("高一3班", updated.cultureClass());

        var cleared = service.updateMemberCultureClass(1L, 20L, "   ");
        assertNull(cleared.cultureClass());
        verify(userMapper, times(2)).update(any(), any());
    }

    @Test
    void batchUpdateMatchesUsernameAndUniqueRealnameAndSkipsAmbiguousOrStaff() {
        ClazzMember m1 = member(1L, 21L);
        ClazzMember m2 = member(1L, 22L);
        ClazzMember m3 = member(1L, 23L);
        ClazzMember mTeacher = member(1L, 10L);
        when(clazzMemberMapper.selectList(any())).thenReturn(List.of(m1, m2, m3, mTeacher));
        when(userMapper.selectById(21L)).thenReturn(user(21L, "alice", "王伟", null));
        when(userMapper.selectById(22L)).thenReturn(user(22L, "bob", "王伟", null));
        when(userMapper.selectById(23L)).thenReturn(user(23L, "charlie", "李明", null));

        var res = service.batchUpdateMemberCultureClasses(1L, List.of(
                new ClazzService.BatchCultureClassItem(null, "ALICE", "高一2班"),
                new ClazzService.BatchCultureClassItem(null, "李明", "高一4班"),
                new ClazzService.BatchCultureClassItem(null, "王伟", "高一5班"),
                new ClazzService.BatchCultureClassItem(10L, null, "高一1班"),
                new ClazzService.BatchCultureClassItem(null, "missing", "高一6班")
        ));

        assertEquals(2, res.updated());
        assertEquals(3, res.skipped().size());
        assertTrue(res.skipped().stream().anyMatch(s -> s.contains("重名")));
        assertTrue(res.skipped().stream().anyMatch(s -> s.contains("教师/管理员")));
        assertTrue(res.skipped().stream().anyMatch(s -> s.contains("未在本班学生中找到")));
    }

    private static ClazzMember member(long clazzId, long userId) {
        ClazzMember m = new ClazzMember();
        m.setClazzId(clazzId);
        m.setUserId(userId);
        return m;
    }

    private static User user(long id, String username, String realname, String cultureClass) {
        User u = new User();
        u.setId(id);
        u.setUsername(username);
        u.setRealname(realname);
        u.setCultureClass(cultureClass);
        return u;
    }
}
