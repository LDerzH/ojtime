package com.ojtime.web.problem;

import com.ojtime.judge.JudgeService;
import com.ojtime.judge.enums.RunStatus;
import com.ojtime.judge.model.RunRequest;
import com.ojtime.judge.model.RunResult;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.UnauthorizedException;
import com.ojtime.web.clazz.ClazzFeatureService;
import com.ojtime.web.common.ResourceNotFoundException;
import com.ojtime.web.contest.entity.Contest;
import com.ojtime.web.contest.mapper.ContestMapper;
import org.springframework.security.access.AccessDeniedException;
import java.time.OffsetDateTime;
import com.ojtime.web.common.TooManyRequestsException;
import com.ojtime.web.problem.dto.RunCodeRequest;
import com.ojtime.web.problem.dto.RunCodeResultVO;
import com.ojtime.web.problem.entity.Problem;
import com.ojtime.web.problem.mapper.ProblemMapper;
import com.ojtime.web.setting.SystemSettingService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@link SelfRunService} 单测：不开真实沙箱，mock judge-core 与依赖。
 *
 * <p>覆盖：请求校验 / 语言与 C++ 编译选项归一 / 资源限制透传 / 结果映射 /
 * 每用户并发 1（429）/ box 槽位耗尽（429）/ 槽位归还 / 权限（未登录、题目不可见）。</p>
 */
class SelfRunServiceTest {

    private JudgeService judgeService;
    private ProblemMapper problemMapper;
    private SystemSettingService settingService;
    private ContestMapper contestMapper;
    private ClazzFeatureService clazzFeatureService;
    private SelfRunService service;

    @BeforeEach
    void setUp() {
        judgeService = mock(JudgeService.class);
        problemMapper = mock(ProblemMapper.class);
        settingService = mock(SystemSettingService.class);
        // 默认题目存在（自测不读题目数据，返回空实体即可）
        when(problemMapper.selectOne(any())).thenReturn(new Problem());
        // 默认 C++ 评测参数（个别用例可覆盖）
        when(settingService.getCppAllowedStds()).thenReturn(List.of("c++17", "c++20"));
        when(settingService.getCppDefaultStd()).thenReturn("c++17");
        when(settingService.isCppDefaultOptimize()).thenReturn(true);
        // 171：自测并发限额由系统设置动态读取，测试默认为 1 槽
        when(settingService.getSelfrunMaxConcurrent(anyInt())).thenReturn(1);
        contestMapper = mock(ContestMapper.class);
        clazzFeatureService = mock(ClazzFeatureService.class);
        service = new SelfRunService(judgeService, problemMapper, settingService, contestMapper, clazzFeatureService, 2);
        setUser(7L);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private static void setUser(Long id) {
        if (id == null) {
            SecurityContextHolder.clearContext();
            return;
        }
        CurrentUser cu = new CurrentUser(id, "u" + id, 0, 0, Set.of());
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(cu, null, List.of()));
    }

    private static RunCodeRequest cppReq(String code) {
        RunCodeRequest req = new RunCodeRequest();
        req.setLanguage("cpp");
        req.setCode(code);
        return req;
    }

    // ---------------- 结果映射 / 资源限制 ----------------

    @Test
    void 正常运行应映射结果并透传资源限制与编译选项() {
        when(settingService.getCppAllowedStds()).thenReturn(List.of("c++17", "c++20"));
        when(settingService.getCppDefaultStd()).thenReturn("c++17");
        when(settingService.isCppDefaultOptimize()).thenReturn(true);
        when(judgeService.run(any(), anyInt()))
                .thenReturn(new RunResult(RunStatus.OK, "8\n", "", 12, 3456, null, false));

        RunCodeResultVO vo = service.run("1000", cppReq("int main(){}"));

        assertEquals("OK", vo.getStatus());
        assertEquals("8\n", vo.getStdout());
        assertEquals("", vo.getStderr());
        assertEquals(12, vo.getTimeMs());
        assertEquals(3456, vo.getMemoryKb());
        assertFalse(vo.isTruncated());

        ArgumentCaptor<RunRequest> cap = ArgumentCaptor.forClass(RunRequest.class);
        verify(judgeService).run(cap.capture(), eq(SelfRunService.BOX_BASE));
        RunRequest rr = cap.getValue();
        assertEquals(SelfRunService.TIME_LIMIT_MS, rr.getTimeLimitMs());
        assertEquals(SelfRunService.MEMORY_LIMIT_KB, rr.getMemoryLimitKb());
        assertEquals(SelfRunService.OUTPUT_LIMIT_BYTES, rr.getOutputLimitBytes());
        assertEquals("c++17", rr.getCppStd());
        assertEquals(Boolean.TRUE, rr.getCppOptimize());
    }

    @Test
    void 截断标记应透传() {
        when(judgeService.run(any(), anyInt()))
                .thenReturn(new RunResult(RunStatus.OK, "AAAA", "", 5, 100, null, true));
        RunCodeResultVO vo = service.run("1000", cppReq("code"));
        assertTrue(vo.isTruncated());
    }

    @Test
    void CE应回传编译信息() {
        when(judgeService.run(any(), anyInt()))
                .thenReturn(new RunResult(RunStatus.CE, "", "", 3, 0, "error: expected ';'", false));
        RunCodeResultVO vo = service.run("1000", cppReq("bad"));
        assertEquals("CE", vo.getStatus());
        assertEquals("error: expected ';'", vo.getCompileMessage());
    }

    @Test
    void python语言不解析Cpp选项() {
        when(judgeService.run(any(), anyInt()))
                .thenReturn(new RunResult(RunStatus.OK, "8\n", "", 1, 2, null, false));
        RunCodeRequest req = new RunCodeRequest();
        req.setLanguage("py");
        req.setCode("print(1)");
        RunCodeResultVO vo = service.run("1000", req);
        assertEquals("OK", vo.getStatus());

        ArgumentCaptor<RunRequest> cap = ArgumentCaptor.forClass(RunRequest.class);
        verify(judgeService).run(cap.capture(), anyInt());
        assertEquals("python", cap.getValue().getLanguage());
        // 非 cpp 不应设置 C++ 编译选项
        assertEquals(null, cap.getValue().getCppStd());
    }

    // ---------------- 校验 ----------------

    @Test
    void 空代码应400() {
        assertThrows(IllegalArgumentException.class, () -> service.run("1000", cppReq("   ")));
        verify(judgeService, never()).run(any(), anyInt());
    }

    @Test
    void 不支持语言应400() {
        RunCodeRequest req = new RunCodeRequest();
        req.setLanguage("rust");
        req.setCode("fn main(){}");
        assertThrows(IllegalArgumentException.class, () -> service.run("1000", req));
        verify(judgeService, never()).run(any(), anyInt());
    }

    @Test
    void 非法Cpp标准应400() {
        when(settingService.getCppAllowedStds()).thenReturn(List.of("c++17"));
        RunCodeRequest req = cppReq("int main(){}");
        req.setCppStd("c++99");
        assertThrows(IllegalArgumentException.class, () -> service.run("1000", req));
        verify(judgeService, never()).run(any(), anyInt());
    }

    @Test
    void cppStd为空时应回退std别名() {
        when(settingService.getCppAllowedStds()).thenReturn(List.of("c++17", "c++20"));
        when(judgeService.run(any(), anyInt()))
                .thenReturn(new RunResult(RunStatus.OK, "", "", 0, 0, null, false));
        RunCodeRequest req = cppReq("int main(){}");
        req.setStd("c++20");
        service.run("1000", req);
        ArgumentCaptor<RunRequest> cap = ArgumentCaptor.forClass(RunRequest.class);
        verify(judgeService).run(cap.capture(), anyInt());
        assertEquals("c++20", cap.getValue().getCppStd());
    }

    // ---------------- 权限 ----------------

    @Test
    void 未登录应401() {
        setUser(null);
        assertThrows(UnauthorizedException.class, () -> service.run("1000", cppReq("code")));
        verify(judgeService, never()).run(any(), anyInt());
    }

    @Test
    void 题目不存在应404() {
        when(problemMapper.selectOne(any())).thenReturn(null);
        assertThrows(ResourceNotFoundException.class, () -> service.run("9999", cppReq("code")));
        verify(judgeService, never()).run(any(), anyInt());
    }

    @Test
    void 班级关闭在线IDE时非比赛自测应403() {
        org.mockito.Mockito.doThrow(new AccessDeniedException("你所在班级已关闭在线 IDE，如需使用请联系老师"))
                .when(clazzFeatureService).requireOnlineIdeEnabled();
        assertThrows(AccessDeniedException.class, () -> service.run("1000", cppReq("code")));
        verify(judgeService, never()).run(any(), anyInt());
    }

    @Test
    void 进行中比赛自测不受在线IDE班级开关限制() {
        Contest contest = new Contest();
        contest.setId(42L);
        contest.setDeleted(false);
        contest.setBeginAt(OffsetDateTime.now().minusMinutes(10));
        contest.setEndAt(OffsetDateTime.now().plusMinutes(30));
        when(contestMapper.selectById(42L)).thenReturn(contest);
        org.mockito.Mockito.doThrow(new AccessDeniedException("你所在班级已关闭在线 IDE，如需使用请联系老师"))
                .when(clazzFeatureService).requireOnlineIdeEnabled();
        when(judgeService.run(any(), anyInt()))
                .thenReturn(new RunResult(RunStatus.OK, "ok\n", "", 1, 2, null, false));

        RunCodeRequest req = cppReq("int main(){}");
        req.setContestId(42L);
        RunCodeResultVO vo = service.run("1000", req);
        assertEquals("OK", vo.getStatus());
        verify(clazzFeatureService, never()).requireOnlineIdeEnabled();
    }

    @Test
    void 开启竞赛模式的比赛即使已结束也不受在线IDE班级开关限制() {
        Contest contest = new Contest();
        contest.setId(43L);
        contest.setDeleted(false);
        contest.setArenaEnabled(true);
        contest.setBeginAt(OffsetDateTime.now().minusDays(2));
        contest.setEndAt(OffsetDateTime.now().minusDays(1));
        when(contestMapper.selectById(43L)).thenReturn(contest);
        org.mockito.Mockito.doThrow(new AccessDeniedException("你所在班级已关闭在线 IDE，如需使用请联系老师"))
                .when(clazzFeatureService).requireOnlineIdeEnabled();
        when(judgeService.run(any(), anyInt()))
                .thenReturn(new RunResult(RunStatus.OK, "ok\n", "", 1, 2, null, false));

        RunCodeRequest req = cppReq("int main(){}");
        req.setContestId(43L);
        RunCodeResultVO vo = service.run("1000", req);
        assertEquals("OK", vo.getStatus());
        verify(clazzFeatureService, never()).requireOnlineIdeEnabled();
    }

    // ---------------- 并发控制 ----------------

    @Test
    void 同一用户并发自测应429() {
        // 在第一次运行“进行中”时，再发一次同用户请求 -> 429
        when(judgeService.run(any(), anyInt())).thenAnswer(inv -> {
            assertThrows(TooManyRequestsException.class, () -> service.run("1000", cppReq("code")));
            return new RunResult(RunStatus.OK, "", "", 0, 0, null, false);
        });
        RunCodeResultVO vo = service.run("1000", cppReq("code"));
        assertEquals("OK", vo.getStatus());
    }

    @Test
    void box槽位耗尽应429() {
        SelfRunService single = new SelfRunService(judgeService, problemMapper, settingService, contestMapper, clazzFeatureService, 1);
        when(judgeService.run(any(), anyInt())).thenAnswer(inv -> {
            // 用户A 占住唯一槽位；切到用户B 请求 -> 无槽位可用 -> 429
            setUser(99L);
            try {
                assertThrows(TooManyRequestsException.class, () -> single.run("1000", cppReq("code")));
            } finally {
                setUser(7L);
            }
            return new RunResult(RunStatus.OK, "", "", 0, 0, null, false);
        });
        single.run("1000", cppReq("code"));
    }

    @Test
    void 槽位应在运行结束后归还() {
        // 单槽位：若能连续两次成功用到同一个槽位，说明第一次运行后槽位已归还
        SelfRunService single = new SelfRunService(judgeService, problemMapper, settingService, contestMapper, clazzFeatureService, 1);
        when(judgeService.run(any(), anyInt()))
                .thenReturn(new RunResult(RunStatus.OK, "", "", 0, 0, null, false));
        single.run("1000", cppReq("code"));
        single.run("1000", cppReq("code"));
        verify(judgeService, times(2)).run(any(), eq(SelfRunService.BOX_BASE));
    }
}
