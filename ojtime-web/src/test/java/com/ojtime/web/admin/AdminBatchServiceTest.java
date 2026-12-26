package com.ojtime.web.admin;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.ojtime.web.admin.dto.BatchResultVO;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.clazz.CampusScope;
import com.ojtime.web.message.PmAdminService;
import com.ojtime.web.message.mute.MuteService;
import com.ojtime.web.message.mute.dto.MuteRowVO;
import com.ojtime.web.problem.ProblemService;
import com.ojtime.web.record.entity.User;
import com.ojtime.web.record.mapper.RecordMapper;
import com.ojtime.web.record.mapper.UserMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * {@link AdminBatchService} 测试（阶段100，Mockito）。
 *
 * <p>覆盖：批量禁言「禁止禁言管理员」逐条失败、去重、无权限 403、导出用户 xlsx 可读。</p>
 */
class AdminBatchServiceTest {

    private MuteService muteService;
    private PmAdminService pmAdminService;
    private ProblemService problemService;
    private UserMapper userMapper;
    private RecordMapper recordMapper;
    private AdminBatchService service;

    @BeforeAll
    static void initMpTableInfo() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, User.class);
    }

    @BeforeEach
    void setUp() {
        muteService = mock(MuteService.class);
        pmAdminService = mock(PmAdminService.class);
        problemService = mock(ProblemService.class);
        userMapper = mock(UserMapper.class);
        recordMapper = mock(RecordMapper.class);
        service = new AdminBatchService(muteService, pmAdminService, problemService, userMapper, recordMapper, new CampusScope(userMapper));
        login(admin());
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private static CurrentUser admin() {
        return new CurrentUser(1L, "admin", 100, 0,
                Set.of(PermKeys.MUTE_APPLY, PermKeys.MUTE_LIFT, PermKeys.PM_DELETE,
                        PermKeys.PROBLEM_DELETE, PermKeys.USER_VIEW, PermKeys.RECORD_VIEW_STAFF));
    }

    private static void login(CurrentUser cu) {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(cu, null, List.of()));
    }

    // ------------------------------------------------------------------
    // 批量禁言
    // ------------------------------------------------------------------

    @Test
    void 批量禁言_禁止禁言管理员逐条失败() {
        when(muteService.apply(eq(10L), anySet(), any(), any())).thenReturn(new MuteRowVO());
        doThrow(new IllegalArgumentException("不能禁言管理员"))
                .when(muteService).apply(eq(9L), anySet(), any(), any());

        BatchResultVO r = service.batchMute(List.of(9L, 10L), List.of("post"), null, "测试");

        assertEquals(2, r.getRequested());
        assertEquals(1, r.getSuccess());
        assertEquals(1, r.getFailed());
        assertEquals(9L, r.getFailures().get(0).getId());
        assertTrue(r.getFailures().get(0).getReason().contains("不能禁言管理员"));
        assertEquals(List.of(10L), r.getSucceededIds());
    }

    @Test
    void 批量禁言_请求去重() {
        when(muteService.apply(any(), anySet(), any(), any())).thenReturn(new MuteRowVO());

        BatchResultVO r = service.batchMute(java.util.Arrays.asList(1L, 1L, 2L, null), List.of("post", "pm"), 3600, null);

        assertEquals(2, r.getRequested());
        assertEquals(2, r.getSuccess());
        assertEquals(0, r.getFailed());
    }

    @Test
    void 批量禁言_空范围被拒() {
        assertThrows(IllegalArgumentException.class,
                () -> service.batchMute(List.of(1L), List.of(), null, null));
    }

    @Test
    void 批量禁言_无权限403() {
        login(new CurrentUser(2L, "stu", 0, 0, Set.of()));
        assertThrows(AccessDeniedException.class,
                () -> service.batchMute(List.of(1L), List.of("post"), null, null));
    }

    @Test
    void 批量删题_需删除或编辑权限() {
        login(new CurrentUser(3L, "t", 10, 0, Set.of(PermKeys.STATS_VIEW)));
        assertThrows(AccessDeniedException.class,
                () -> service.batchProblemDelete(List.of(1L)));
    }

    // ------------------------------------------------------------------
    // 导出
    // ------------------------------------------------------------------

    @Test
    void 导出用户_xlsx可读且含表头与数据() throws Exception {
        User u = new User();
        u.setId(11L);
        u.setUsername("stu01");
        u.setRealname("张三");
        u.setEmail("s@example.com");
        u.setStatus(0);
        u.setIsOwner(false);
        when(userMapper.selectList(any())).thenReturn(List.of(u));

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        service.exportUsers(out);

        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(out.toByteArray()))) {
            var sheet = wb.getSheetAt(0);
            assertEquals("ID", sheet.getRow(0).getCell(0).getStringCellValue());
            assertEquals("用户名", sheet.getRow(0).getCell(1).getStringCellValue());
            assertEquals("stu01", sheet.getRow(1).getCell(1).getStringCellValue());
            assertEquals("张三", sheet.getRow(1).getCell(2).getStringCellValue());
            assertEquals("正常", sheet.getRow(1).getCell(5).getStringCellValue());
        }
    }

    @Test
    void 导出用户_无权限403() {
        login(new CurrentUser(4L, "stu2", 0, 0, Set.of()));
        assertThrows(AccessDeniedException.class,
                () -> service.exportUsers(new ByteArrayOutputStream()));
    }
}
