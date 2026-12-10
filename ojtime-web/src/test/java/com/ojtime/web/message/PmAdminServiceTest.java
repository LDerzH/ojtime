package com.ojtime.web.message;

import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.common.ResourceNotFoundException;
import com.ojtime.web.message.dto.AdminPmMessageVO;
import com.ojtime.web.message.dto.AdminPmPageVO;
import com.ojtime.web.message.entity.Message;
import com.ojtime.web.message.mapper.MessageMapper;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@link PmAdminService} 测试（阶段99，Mockito）+ {@link MessageMapper} 读接口软删过滤静态校验。
 *
 * <p>覆盖：软删 / 恢复 / 回收站 / purge / 无权限 403，以及 selectThreads SQL 含
 * {@code deleted_at IS NULL}（保证软删对普通读接口生效）。</p>
 */
class PmAdminServiceTest {

    private MessageMapper messageMapper;
    private PmAdminService service;

    /**
     * 纯单测环境 MyBatis-Plus 未初始化表元信息，{@code LambdaUpdateWrapper.set(lambda,...)}
     * 会提前解析列而报「can not find lambda cache」。此处手动初始化（生产由 MP 启动扫描完成）。
     */
    @BeforeAll
    static void initMpTableInfo() {
        MapperBuilderAssistant assistant =
                new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, Message.class);
    }

    @BeforeEach
    void setUp() {
        messageMapper = mock(MessageMapper.class);
        service = new PmAdminService(messageMapper);
        login(admin());
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private static CurrentUser admin() {
        return new CurrentUser(1L, "admin", 100, 0,
                Set.of(PermKeys.PM_VIEW, PermKeys.PM_DELETE, PermKeys.PM_RESTORE));
    }

    private static void login(CurrentUser cu) {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(cu, null, List.of()));
    }

    @Test
    void 软删_写入deleted列() {
        Message m = new Message();
        m.setId(5L);
        when(messageMapper.selectById(5L)).thenReturn(m);

        service.softDelete(5L);

        verify(messageMapper).updateById(any(Message.class));
        org.mockito.ArgumentCaptor<Message> cap = org.mockito.ArgumentCaptor.forClass(Message.class);
        verify(messageMapper).updateById(cap.capture());
        assertEquals(5L, cap.getValue().getId());
        org.junit.jupiter.api.Assertions.assertNotNull(cap.getValue().getDeletedAt());
        assertEquals(1L, cap.getValue().getDeletedBy());
    }

    @Test
    void 软删_不存在_404() {
        when(messageMapper.selectById(5L)).thenReturn(null);
        assertThrows(ResourceNotFoundException.class, () -> service.softDelete(5L));
    }

    @Test
    void 软删_无权限_403() {
        login(new CurrentUser(2L, "stu", 0, 0, Set.of()));
        assertThrows(AccessDeniedException.class, () -> service.softDelete(5L));
    }

    @Test
    void 恢复_清空软删列() {
        Message m = new Message();
        m.setId(5L);
        when(messageMapper.selectById(5L)).thenReturn(m);

        service.restore(5L);

        // 用 update(null, wrapper) 显式 set null，绕过 NOT_NULL 策略
        verify(messageMapper).update(isNull(), any());
    }

    @Test
    void 恢复_无权限_403() {
        login(new CurrentUser(2L, "stu", 0, 0, Set.of()));
        assertThrows(AccessDeniedException.class, () -> service.restore(5L));
    }

    @Test
    void purge_返回删除条数() {
        when(messageMapper.delete(any())).thenReturn(4);
        assertEquals(4, service.purgeBefore(90));
        verify(messageMapper).delete(any());
    }

    @Test
    void 回收站_列出已软删() {
        AdminPmMessageVO row = new AdminPmMessageVO();
        row.setId(5L);
        row.setContent("已删内容");
        when(messageMapper.countRecycle()).thenReturn(1L);
        when(messageMapper.selectRecycle(any(Long.class), any(Long.class))).thenReturn(List.of(row));

        AdminPmPageVO vo = service.recycle(1, 20);

        assertEquals(1, vo.getTotal());
        assertEquals(5L, vo.getItems().get(0).getId());
    }

    @Test
    void 查看私信_无权限_403() {
        login(new CurrentUser(2L, "stu", 0, 0, Set.of()));
        assertThrows(AccessDeniedException.class, () -> service.recycle(1, 20));
        assertThrows(AccessDeniedException.class, () -> service.threads(null, 1, 20));
    }

    @Test
    void selectThreads_SQL过滤软删() throws Exception {
        Method m = MessageMapper.class.getMethod("selectThreads", Long.class);
        Select select = m.getAnnotation(Select.class);
        org.junit.jupiter.api.Assertions.assertNotNull(select, "selectThreads 应带 @Select");
        String sql = String.join("\n", select.value());
        assertTrue(sql.contains("deleted_at IS NULL"), "会话列表 SQL 必须过滤软删");
    }
}
