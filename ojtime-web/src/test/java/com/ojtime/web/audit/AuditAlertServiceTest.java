package com.ojtime.web.audit;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ojtime.web.audit.entity.AuditAlert;
import com.ojtime.web.audit.entity.AuditLog;
import com.ojtime.web.audit.mapper.AuditAlertMapper;
import com.ojtime.web.audit.mapper.AuditLogMapper;
import com.ojtime.web.message.mapper.MessageMapper;
import com.ojtime.web.record.entity.User;
import com.ojtime.web.record.mapper.UserMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@link AuditAlertService} 测试（阶段100，Mockito）。
 *
 * <p>覆盖：规则匹配（删除 / 角色 / 禁言）、阈值命中与未命中、同窗口去重、
 * 窗口对齐。</p>
 */
class AuditAlertServiceTest {

    private AuditLogMapper auditLogMapper;
    private AuditAlertMapper alertMapper;
    private UserMapper userMapper;
    private MessageMapper messageMapper;
    private AuditAlertService service;

    /**
     * 纯单测环境 MyBatis-Plus 未初始化表元信息，{@code LambdaQueryWrapper} 会提前解析列而报错。
     * 此处手动初始化（生产由 MP 启动扫描完成）。
     */
    @BeforeAll
    static void initMpTableInfo() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, AuditLog.class);
        TableInfoHelper.initTableInfo(assistant, AuditAlert.class);
        TableInfoHelper.initTableInfo(assistant, User.class);
    }

    @BeforeEach
    void setUp() {
        auditLogMapper = mock(AuditLogMapper.class);
        alertMapper = mock(AuditAlertMapper.class);
        userMapper = mock(UserMapper.class);
        messageMapper = mock(MessageMapper.class);
        service = new AuditAlertService(auditLogMapper, alertMapper, userMapper, messageMapper, new ObjectMapper());
        when(userMapper.selectList(any())).thenReturn(List.of());
    }

    // ------------------------------------------------------------------
    // 规则匹配
    // ------------------------------------------------------------------

    @Test
    void 删除规则匹配口径() {
        assertTrue(AuditAlertService.isDeleteAction("problem.delete"));
        assertTrue(AuditAlertService.isDeleteAction("discuss.delete"));
        assertTrue(AuditAlertService.isDeleteAction("user.delete"));
        // 私信删除归「禁言 / 私信」规则，不算批量删除
        assertFalse(AuditAlertService.isDeleteAction("pm.delete"));
        assertFalse(AuditAlertService.isDeleteAction("problem.update"));
        assertFalse(AuditAlertService.isDeleteAction(null));
    }

    @Test
    void 角色规则匹配口径() {
        assertTrue(AuditAlertService.isRoleAction("user.roles.batch"));
        assertTrue(AuditAlertService.isRoleAction("user.roles.set"));
        assertTrue(AuditAlertService.isRoleAction("role.update"));
        assertTrue(AuditAlertService.isRoleAction("role.delete"));
        assertFalse(AuditAlertService.isRoleAction("user.update"));
        assertFalse(AuditAlertService.isRoleAction(null));
    }

    @Test
    void 禁言私信规则匹配口径() {
        assertTrue(AuditAlertService.isMuteOrPmDeleteAction("mute.apply"));
        assertTrue(AuditAlertService.isMuteOrPmDeleteAction("mute.lift"));
        assertTrue(AuditAlertService.isMuteOrPmDeleteAction("pm.delete"));
        assertFalse(AuditAlertService.isMuteOrPmDeleteAction("pm.restore"));
        assertFalse(AuditAlertService.isMuteOrPmDeleteAction("problem.delete"));
        assertFalse(AuditAlertService.isMuteOrPmDeleteAction(null));
    }

    @Test
    void 窗口按十分钟对齐() {
        OffsetDateTime now = OffsetDateTime.parse("2026-09-30T03:17:45+08:00");
        OffsetDateTime start = AuditAlertService.currentWindowStart(now, 10);
        assertEquals(OffsetDateTime.parse("2026-09-30T03:10:00+08:00"), start);
    }

    // ------------------------------------------------------------------
    // 命中 / 未命中 / 去重
    // ------------------------------------------------------------------

    @Test
    void 命中阈值生成告警() {
        when(auditLogMapper.selectList(any())).thenReturn(rows("problem.delete", 5L, "bob", 21));
        when(alertMapper.selectCount(any())).thenReturn(0L);

        int created = service.scan();

        assertEquals(1, created);
        ArgumentCaptor<AuditAlert> cap = ArgumentCaptor.forClass(AuditAlert.class);
        verify(alertMapper).insert(cap.capture());
        AuditAlert a = cap.getValue();
        assertEquals(AuditAlertService.RULE_MASS_DELETE, a.getRule());
        assertEquals(5L, a.getActorId());
        assertEquals(21, a.getAlarmCount());
        assertEquals(AuditAlertService.THRESHOLD_DELETE, a.getThreshold());
        assertEquals(0, a.getAckStatus());
    }

    @Test
    void 未达阈值不告警() {
        when(auditLogMapper.selectList(any())).thenReturn(rows("problem.delete", 5L, "bob", 20));
        when(alertMapper.selectCount(any())).thenReturn(0L);

        assertEquals(0, service.scan());
        verify(alertMapper, never()).insert(any(AuditAlert.class));
    }

    @Test
    void 同窗口重复扫描去重() {
        when(auditLogMapper.selectList(any())).thenReturn(rows("mute.apply", 7L, "carol", 25));
        when(alertMapper.selectCount(any())).thenReturn(1L); // 已存在同窗口告警

        assertEquals(0, service.scan());
        verify(alertMapper, never()).insert(any(AuditAlert.class));
    }

    @Test
    void 角色变更阈值命中() {
        when(auditLogMapper.selectList(any())).thenReturn(rows("user.roles.batch", 9L, "dave", 11));
        when(alertMapper.selectCount(any())).thenReturn(0L);

        assertEquals(1, service.scan());
        ArgumentCaptor<AuditAlert> cap = ArgumentCaptor.forClass(AuditAlert.class);
        verify(alertMapper).insert(cap.capture());
        assertEquals(AuditAlertService.RULE_MASS_ROLE, cap.getValue().getRule());
        assertEquals(11, cap.getValue().getAlarmCount());
    }

    // ------------------------------------------------------------------
    // 内部：造 n 条指定动作的审计行（同一操作人）
    // ------------------------------------------------------------------

    private static List<AuditLog> rows(String action, long actorId, String actorName, int n) {
        List<AuditLog> list = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            AuditLog e = new AuditLog();
            e.setId((long) i + 1);
            e.setAction(action);
            e.setActorId(actorId);
            e.setActorName(actorName);
            e.setCreatedAt(OffsetDateTime.now());
            list.add(e);
        }
        return list;
    }
}
