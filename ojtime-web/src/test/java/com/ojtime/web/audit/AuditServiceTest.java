package com.ojtime.web.audit;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.ojtime.web.audit.dto.AuditLogPageVO;
import com.ojtime.web.audit.dto.AuditLogVO;
import com.ojtime.web.audit.entity.AuditLog;
import com.ojtime.web.audit.mapper.AuditLogMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.OffsetDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@link AuditService} 测试（阶段57，Mockito）：写入默认值 / 空动作跳过 / 过期清理 / 分页查询。
 */
class AuditServiceTest {

    private AuditLogMapper mapper;
    private AuditRefResolver refResolver;
    private AuditService service;

    @BeforeEach
    void setUp() {
        mapper = mock(AuditLogMapper.class);
        refResolver = mock(AuditRefResolver.class);
        service = new AuditService(mapper, refResolver, org.mockito.Mockito.mock(com.ojtime.web.clazz.CampusScope.class));
    }

    @Test
    void 写入时补全时间与成功标记() {
        AuditLog entry = new AuditLog();
        entry.setAction("problem.create");
        entry.setTargetType("problem");

        service.record(entry);

        ArgumentCaptor<AuditLog> cap = ArgumentCaptor.forClass(AuditLog.class);
        verify(mapper).insert(cap.capture());
        assertNotNull(cap.getValue().getCreatedAt());
        assertTrue(cap.getValue().getSuccess());
    }

    @Test
    void 空动作不落库() {
        service.record(new AuditLog());
        verify(mapper, never()).insert(any(com.ojtime.web.audit.entity.AuditLog.class));
    }

    @Test
    void 超长详情被截断() {
        AuditLog entry = new AuditLog();
        entry.setAction("x");
        entry.setDetail("a".repeat(25000));

        service.record(entry);

        ArgumentCaptor<AuditLog> cap = ArgumentCaptor.forClass(AuditLog.class);
        verify(mapper).insert(cap.capture());
        assertTrue(cap.getValue().getDetail().length() < 25000);
        assertTrue(cap.getValue().getDetail().endsWith("…(truncated)"));
    }

    @Test
    void 清理删除早于cutoff的记录并返回条数() {
        when(mapper.selectCount(any())).thenReturn(3L);

        int deleted = service.cleanupBefore(OffsetDateTime.now().minusDays(90));

        assertEquals(3, deleted);
        verify(mapper).delete(any());
    }

    @Test
    void 清理cutoff为空则不动作() {
        assertEquals(0, service.cleanupBefore(null));
        verify(mapper, never()).delete(any());
    }

    @Test
    void 分页查询返回翻译后的条目() {
        AuditLog row = new AuditLog();
        row.setId(10L);
        row.setAction("problem.create");
        row.setTargetType("problem");
        row.setTargetId("1559");
        row.setActorName("admin");
        row.setDetail("{\"args\":[{\"pid\":\"1001\",\"title\":\"乘法问题\"}],\"durationMs\":1}");
        row.setSuccess(true);
        Page<AuditLog> page = new Page<>(1, 20);
        page.setTotal(1);
        page.setRecords(List.of(row));
        doReturn(page).when(mapper).selectPage(any(), any());
        when(refResolver.resolveProblems(any())).thenReturn(java.util.Map.of(
                1559L, new AuditRefResolver.ProblemRef(1559L, "1001", "乘法问题")));

        AuditLogPageVO vo = service.list(null, null, null, null, null, null, 1, 20);

        assertEquals(1, vo.getTotal());
        assertEquals(1, vo.getItems().size());
        assertEquals("新建题目", vo.getItems().get(0).getActionLabel());
        assertEquals("新建题目 1001《乘法问题》", vo.getItems().get(0).getSummary());
        assertEquals("/problems/1001", vo.getItems().get(0).getTargetRoute());
    }

    @Test
    void 用户目标解析出显示名与用户路由() {
        AuditLog row = new AuditLog();
        row.setId(11L);
        row.setAction("coin.adjust");
        row.setTargetType("user");
        row.setTargetId("11");
        row.setDetail("{\"args\":[11,5,\"审计验证\",1],\"durationMs\":1}");
        row.setSuccess(true);
        Page<AuditLog> page = new Page<>(1, 20);
        page.setTotal(1);
        page.setRecords(List.of(row));
        doReturn(page).when(mapper).selectPage(any(), any());
        when(refResolver.resolveUsers(any())).thenReturn(java.util.Map.of(
                "11", new AuditRefResolver.UserRef(11L, "stu01", "张三")));

        AuditLogPageVO vo = service.list(null, null, null, null, null, null, 1, 20);
        AuditLogVO item = vo.getItems().get(0);

        assertEquals("stu01（张三）", item.getTargetDisplayName());
        assertEquals("/user/11", item.getTargetRoute());
        assertEquals("向用户 stu01 发放 5 哇点（理由：审计验证）", item.getSummary());
    }

    @Test
    void 动作清单包含目录项() {
        when(mapper.selectList(any())).thenReturn(List.of());

        var actions = service.availableActions();

        assertTrue(actions.stream().anyMatch(a -> "problem.create".equals(a.getValue())));
        assertTrue(actions.stream().anyMatch(a -> "user.password.reset".equals(a.getValue())));
    }
}
