package com.ojtime.web.realname;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.clazz.CampusScope;
import com.ojtime.web.clazz.TeachingScope;
import com.ojtime.web.clazz.mapper.ClazzMapper;
import com.ojtime.web.clazz.mapper.ClazzMemberMapper;
import com.ojtime.web.forcenotice.ForceNoticeService;
import com.ojtime.web.grade.GradeService;
import com.ojtime.web.moderation.AccountReviewHistory;
import com.ojtime.web.realname.dto.RealnameReviewRequest;
import com.ojtime.web.record.entity.User;
import com.ojtime.web.record.mapper.UserMapper;
import com.ojtime.web.role.RoleService;
import com.ojtime.web.role.UserRoleService;
import com.ojtime.web.role.mapper.UserRoleMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RealnameApproveCultureClassTest {

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void approveAcceptsCorrectedCultureClassAndRejectsInvalid() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), User.class);
        UserMapper userMapper = mock(UserMapper.class);
        CampusScope campusScope = mock(CampusScope.class);
        when(campusScope.canCross(any(), any())).thenReturn(true);
        RealnameSettings settings = mock(RealnameSettings.class);
        when(settings.statusRoleIds()).thenReturn(List.of());

        GradeService gradeService = mock(GradeService.class);
        when(gradeService.campusIdOf(2L)).thenReturn(1L);

        RealnameService service = new RealnameService(
                userMapper, mock(ClazzMapper.class), mock(ClazzMemberMapper.class),
                mock(UserRoleMapper.class), mock(UserRoleService.class), mock(RoleService.class),
                settings, gradeService, mock(AccountReviewHistory.class),
                campusScope, mock(TeachingScope.class), mock(ForceNoticeService.class));

        CurrentUser admin = new CurrentUser(1L, "admin", 100, 0,
                Set.of(PermKeys.REALNAME_REVIEW, PermKeys.REALNAME_REVIEW_SCHOOL));
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(admin, null, List.of()));

        User pending = new User();
        pending.setId(7L);
        pending.setUsername("stu7");
        pending.setRealname("张三");
        pending.setRealnameStatus(RealnameStatus.PENDING);
        pending.setCampusId(1L);
        pending.setGradeId(2L);
        pending.setCultureClass("高一1班");
        when(userMapper.selectOne(any())).thenReturn(pending);
        when(userMapper.selectById(7L)).thenReturn(pending);
        when(userMapper.update(any(), any())).thenReturn(1);

        RealnameReviewRequest bad = new RealnameReviewRequest();
        bad.setCultureClass("班".repeat(33));
        assertThrows(IllegalArgumentException.class, () -> service.approve(7L, bad));

        RealnameReviewRequest req = new RealnameReviewRequest();
        req.setCultureClass(" 高一3班 ");
        var me = service.approve(7L, req);
        verify(userMapper).update(any(), any());
        assertEquals("stu7", me.getUsername());
    }
}
