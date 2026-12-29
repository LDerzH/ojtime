package com.ojtime.web.problem;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.clazz.CampusScope;
import com.ojtime.web.problem.dto.ProblemAttachmentVO;
import com.ojtime.web.problem.entity.Problem;
import com.ojtime.web.problem.entity.ProblemAttachment;
import com.ojtime.web.problem.mapper.ProblemAttachmentMapper;
import com.ojtime.web.record.entity.User;
import com.ojtime.web.record.mapper.UserMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 题目附件按校区隔离测试（使用真实 {@link CampusScope}）。
 */
class ProblemAttachmentCampusTest {

    private static final long PROBLEM_ID = 1001L;
    private static final long ATTACHMENT_ID = 2001L;
    private static final long CAMPUS_HEJIAN = 1L;
    private static final long CAMPUS_QINGHE = 2L;
    private static final byte[] PAYLOAD = "sample attachment content".getBytes(StandardCharsets.UTF_8);

    private ProblemAttachmentMapper attachmentMapper;
    private ProblemAttachmentStorageService storage;
    private ProblemService problemService;
    private UserMapper userMapper;
    private ProblemAttachmentService service;

    @BeforeAll
    static void initMpTableInfo() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, ProblemAttachment.class);
        TableInfoHelper.initTableInfo(assistant, User.class);
    }

    @BeforeEach
    void setUp() {
        attachmentMapper = mock(ProblemAttachmentMapper.class);
        storage = mock(ProblemAttachmentStorageService.class);
        problemService = mock(ProblemService.class);
        userMapper = mock(UserMapper.class);
        service = new ProblemAttachmentService(
                attachmentMapper, storage, problemService, new CampusScope(userMapper));

        Problem problem = new Problem();
        problem.setId(PROBLEM_ID);
        problem.setCampusId(CAMPUS_HEJIAN);
        problem.setIsPublic(true);
        problem.setContent("详见 sample.txt");
        when(problemService.requireViewable(PROBLEM_ID)).thenReturn(problem);

        ProblemAttachment att = new ProblemAttachment();
        att.setId(ATTACHMENT_ID);
        att.setProblemId(PROBLEM_ID);
        att.setFilename("sample.txt");
        att.setExt("txt");
        att.setMime("text/plain");
        att.setSizeBytes((long) PAYLOAD.length);
        att.setStoragePath("att/sample.txt");
        when(attachmentMapper.selectList(any())).thenReturn(List.of(att));
        when(attachmentMapper.selectById(ATTACHMENT_ID)).thenReturn(att);
        when(storage.load("att/sample.txt")).thenReturn(PAYLOAD);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private void loginWithCampus(long userId, String username, Long campusId, Set<String> perms) {
        User u = new User();
        u.setId(userId);
        u.setCampusId(campusId);
        when(userMapper.selectById(userId)).thenReturn(u);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(
                        new CurrentUser(userId, username, 1, 0, perms), null, List.of()));
    }

    @Test
    void 本校区学生和教师_可列出并下载附件() {
        loginWithCampus(10L, "stu_hj", CAMPUS_HEJIAN, Set.of());
        List<ProblemAttachmentVO> stuList = service.list(PROBLEM_ID);
        assertEquals(1, stuList.size());
        assertArrayEquals(PAYLOAD, service.download(PROBLEM_ID, ATTACHMENT_ID).bytes());

        loginWithCampus(11L, "tea_hj", CAMPUS_HEJIAN, Set.of(PermKeys.PROBLEM_VIEW_STAFF));
        List<ProblemAttachmentVO> teaList = service.list(PROBLEM_ID);
        assertEquals(1, teaList.size());
        assertArrayEquals(PAYLOAD, service.download(PROBLEM_ID, ATTACHMENT_ID).bytes());
    }

    @Test
    void 跨校区学生和普通教师_列表为空且禁止下载与预览() {
        loginWithCampus(20L, "stu_qh", CAMPUS_QINGHE, Set.of());
        assertTrue(service.list(PROBLEM_ID).isEmpty());
        assertThrows(AccessDeniedException.class, () -> service.download(PROBLEM_ID, ATTACHMENT_ID));
        assertThrows(AccessDeniedException.class, () -> service.readText(PROBLEM_ID, ATTACHMENT_ID));

        loginWithCampus(21L, "tea_qh", CAMPUS_QINGHE, Set.of(PermKeys.PROBLEM_VIEW_STAFF));
        assertTrue(service.list(PROBLEM_ID).isEmpty());
        assertThrows(AccessDeniedException.class, () -> service.download(PROBLEM_ID, ATTACHMENT_ID));
        assertThrows(AccessDeniedException.class, () -> service.readText(PROBLEM_ID, ATTACHMENT_ID));
    }

    @Test
    void 未登录游客_列表为空且禁止下载() {
        SecurityContextHolder.clearContext();
        assertTrue(service.list(PROBLEM_ID).isEmpty());
        assertThrows(AccessDeniedException.class, () -> service.download(PROBLEM_ID, ATTACHMENT_ID));
    }

    @Test
    void 校级管理员_可跨校区列出并下载附件() {
        loginWithCampus(30L, "admin_school", CAMPUS_QINGHE,
                Set.of(PermKeys.PROBLEM_VIEW_STAFF, PermKeys.PROBLEM_VIEW_SCHOOL));
        List<ProblemAttachmentVO> list = service.list(PROBLEM_ID);
        assertEquals(1, list.size());
        assertArrayEquals(PAYLOAD, service.download(PROBLEM_ID, ATTACHMENT_ID).bytes());
    }
}
