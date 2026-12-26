package com.ojtime.web.message.mute;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.clazz.CampusScope;
import com.ojtime.web.message.entity.Message;
import com.ojtime.web.message.entity.UserMute;
import com.ojtime.web.message.mapper.MessageMapper;
import com.ojtime.web.message.mapper.UserMuteMapper;
import com.ojtime.web.message.mute.dto.MutePageVO;
import com.ojtime.web.message.mute.dto.MuteRowVO;
import com.ojtime.web.record.entity.User;
import com.ojtime.web.record.mapper.UserMapper;
import com.ojtime.web.role.RolePermissionResolver;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@link MuteService} / {@link MuteGuard} 测试（阶段99，Mockito）。
 *
 * <p>覆盖：apply（成功 / 禁言自己 / 禁言管理员 / 目标持 mute.apply / 无权限 / 未知范围）、
 * lift、到期 expireDue、isMuted 命中范围、list、以及 MuteGuard 文案。</p>
 */
class MuteServiceTest {

    private UserMuteMapper muteMapper;
    private UserMapper userMapper;
    private MessageMapper messageMapper;
    private RolePermissionResolver resolver;
    private MuteService service;

    /**
     * 纯单测环境 MyBatis-Plus 未初始化表元信息，{@code LambdaUpdateWrapper.set(lambda,...)}
     * 会提前解析列而报「can not find lambda cache」。此处手动初始化（生产由 MP 启动扫描完成）。
     */
    @BeforeAll
    static void initMpTableInfo() {
        MapperBuilderAssistant assistant =
                new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, UserMute.class);
        TableInfoHelper.initTableInfo(assistant, Message.class);
    }

    @BeforeEach
    void setUp() {
        muteMapper = mock(UserMuteMapper.class);
        userMapper = mock(UserMapper.class);
        messageMapper = mock(MessageMapper.class);
        resolver = mock(RolePermissionResolver.class);
        service = new MuteService(muteMapper, userMapper, messageMapper, resolver, new ObjectMapper(), new CampusScope(userMapper));
        login(admin());
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private static CurrentUser admin() {
        return new CurrentUser(1L, "admin", 100, 0,
                Set.of(PermKeys.MUTE_APPLY, PermKeys.MUTE_LIFT, PermKeys.MUTE_VIEW));
    }

    private static void login(CurrentUser cu) {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(cu, null, List.of()));
    }

    private static User user(long id, String name) {
        User u = new User();
        u.setId(id);
        u.setUsername(name);
        return u;
    }

    private void stubTarget(long uid, String name) {
        when(userMapper.selectById(uid)).thenReturn(user(uid, name));
        when(resolver.isProtected(uid)).thenReturn(false);
        when(resolver.effectivePermissions(eq(uid), any())).thenReturn(Set.of());
    }

    // ------------------------------------------------------------------
    // apply
    // ------------------------------------------------------------------

    @Test
    void 禁言_成功_永久() {
        stubTarget(9L, "stu01");
        UserMute saved = new UserMute();
        saved.setId(100L);
        saved.setUserId(9L);
        saved.setScope("[\"post\",\"pm\"]");
        saved.setMutedBy(1L);
        saved.setMutedAt(OffsetDateTime.now());
        saved.setActive(true);
        when(muteMapper.selectById(any())).thenReturn(saved);
        when(userMapper.selectBatchIds(any())).thenReturn(List.of(user(9L, "stu01"), user(1L, "admin")));

        MuteRowVO vo = service.apply(9L, Set.of(MuteScope.POST, MuteScope.PM), null, "刷屏");

        assertEquals(9L, vo.getUserId());
        assertEquals("stu01", vo.getUsername());
        assertEquals(List.of(MuteScope.POST, MuteScope.PM), vo.getScope());
        assertTrue(vo.isActive());
        verify(muteMapper).insert(any(UserMute.class));
        // 下发系统通知（from=admin）
        verify(messageMapper).insert(any(Message.class));
    }

    @Test
    void 禁言_限时_写入到期时间() {
        stubTarget(9L, "stu01");
        UserMute saved = new UserMute();
        saved.setId(101L);
        saved.setUserId(9L);
        saved.setScope("[\"record\"]");
        saved.setActive(true);
        saved.setMutedAt(OffsetDateTime.now());
        saved.setExpiresAt(OffsetDateTime.now().plusHours(2));
        when(muteMapper.selectById(any())).thenReturn(saved);
        when(userMapper.selectBatchIds(any())).thenReturn(List.of(user(9L, "stu01")));

        MuteRowVO vo = service.apply(9L, Set.of(MuteScope.RECORD), Duration.ofHours(2), "重复违规提交");

        assertNotNull(vo.getExpiresAt());
        verify(muteMapper).insert(any(UserMute.class));
    }

    @Test
    void 禁言自己_拒绝() {
        assertThrows(IllegalArgumentException.class,
                () -> service.apply(1L, Set.of(MuteScope.POST), null, null));
        verify(muteMapper, never()).insert(any(UserMute.class));
    }

    @Test
    void 禁言受保护账号_拒绝() {
        // 阶段194：保护范围从「仅 owner」扩展为「owner + 系统账号」，统一走 isProtected
        when(userMapper.selectById(8L)).thenReturn(user(8L, "LDerzH"));
        when(resolver.isProtected(8L)).thenReturn(true);
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> service.apply(8L, Set.of(MuteScope.POST), null, null));
        assertEquals("不能禁言管理员", ex.getMessage());
        verify(muteMapper, never()).insert(any(UserMute.class));
    }

    @Test
    void 禁言持有mute_apply的人_拒绝() {
        when(userMapper.selectById(7L)).thenReturn(user(7L, "other-admin"));
        when(resolver.isProtected(7L)).thenReturn(false);
        when(resolver.effectivePermissions(eq(7L), any())).thenReturn(Set.of(PermKeys.MUTE_APPLY));
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> service.apply(7L, Set.of(MuteScope.POST), null, null));
        assertEquals("不能禁言管理员", ex.getMessage());
    }

    @Test
    void 无mute_apply权限_403() {
        login(new CurrentUser(2L, "stu", 0, 0, Set.of()));
        assertThrows(AccessDeniedException.class,
                () -> service.apply(9L, Set.of(MuteScope.POST), null, null));
    }

    @Test
    void 未知范围_拒绝() {
        stubTarget(9L, "stu01");
        assertThrows(IllegalArgumentException.class,
                () -> service.apply(9L, Set.of("nope"), null, null));
    }

    @Test
    void 空范围_拒绝() {
        stubTarget(9L, "stu01");
        assertThrows(IllegalArgumentException.class,
                () -> service.apply(9L, Set.of(), null, null));
    }

    // ------------------------------------------------------------------
    // lift / expire
    // ------------------------------------------------------------------

    @Test
    void 解除禁言_成功并通知() {
        when(userMapper.selectById(9L)).thenReturn(user(9L, "stu01"));
        when(muteMapper.update(any(), any())).thenReturn(1);

        service.lift(9L);

        verify(muteMapper).update(any(), any());
        verify(messageMapper).insert(any(Message.class));
    }

    @Test
    void 解除禁言_无权限_403() {
        login(new CurrentUser(2L, "stu", 0, 0, Set.of()));
        assertThrows(AccessDeniedException.class, () -> service.lift(9L));
    }

    @Test
    void 到期自动解除_返回处理条数() {
        when(muteMapper.update(any(), any())).thenReturn(3);
        assertEquals(3, service.expireDue());
    }

    // ------------------------------------------------------------------
    // isMuted / activeMute / list
    // ------------------------------------------------------------------

    @Test
    void isMuted_命中范围() {
        UserMute m = new UserMute();
        m.setId(1L);
        m.setUserId(9L);
        m.setScope("[\"post\",\"pm\"]");
        m.setActive(true);
        m.setMutedAt(OffsetDateTime.now());
        when(muteMapper.selectList(any())).thenReturn(List.of(m));

        assertTrue(service.isMuted(9L, MuteScope.POST));
        assertTrue(service.isMuted(9L, MuteScope.PM));
        assertFalse(service.isMuted(9L, MuteScope.RECORD));
    }

    @Test
    void activeMute_返回当前生效() {
        UserMute m = new UserMute();
        m.setId(1L);
        m.setUserId(9L);
        m.setScope("[\"record\"]");
        m.setReason("刷分");
        m.setActive(true);
        m.setMutedAt(OffsetDateTime.now());
        m.setExpiresAt(OffsetDateTime.now().plusDays(2));
        when(muteMapper.selectList(any())).thenReturn(List.of(m));

        ActiveMute am = service.activeMute(9L).orElseThrow();
        assertTrue(am.covers(MuteScope.RECORD));
        assertFalse(am.permanent());
        assertNotNull(am.remaining());
    }

    @Test
    void list_分页返回行() {
        UserMute m = new UserMute();
        m.setId(1L);
        m.setUserId(9L);
        m.setScope("[\"post\"]");
        m.setActive(true);
        m.setMutedAt(OffsetDateTime.now());
        Page<UserMute> page = new Page<>(1, 20);
        page.setTotal(1);
        page.setRecords(List.of(m));
        when(muteMapper.selectPage(any(), any())).thenReturn(page);
        when(userMapper.selectBatchIds(any())).thenReturn(List.of(user(9L, "stu01")));

        MutePageVO vo = service.list(true, 1, 20);

        assertEquals(1, vo.getTotal());
        assertEquals("stu01", vo.getItems().get(0).getUsername());
    }

    // ------------------------------------------------------------------
    // MuteGuard
    // ------------------------------------------------------------------

    @Test
    void MuteGuard_命中抛出含原因与剩余() {
        new MuteGuard(service);
        UserMute m = new UserMute();
        m.setId(1L);
        m.setUserId(9L);
        m.setScope("[\"post\"]");
        m.setReason("刷屏");
        m.setActive(true);
        m.setMutedAt(OffsetDateTime.now());
        m.setExpiresAt(OffsetDateTime.now().plusDays(2).plusHours(3).plusMinutes(1));
        when(muteMapper.selectList(any())).thenReturn(List.of(m));

        AccessDeniedException ex = assertThrows(AccessDeniedException.class,
                () -> MuteGuard.check(9L, MuteScope.POST));
        assertTrue(ex.getMessage().contains("刷屏"));
        assertTrue(ex.getMessage().contains("2 天 3 小时"));
    }

    @Test
    void MuteGuard_永久文案() {
        String msg = MuteGuard.buildMessage(new ActiveMute(1L, 9L, Set.of("post"), null,
                OffsetDateTime.now(), null));
        assertTrue(msg.contains("永久禁言"));
        assertTrue(msg.contains("未记录具体原因"));
    }

    @Test
    void MuteGuard_未命中放行() {
        new MuteGuard(service);
        when(muteMapper.selectList(any())).thenReturn(List.of());
        MuteGuard.check(9L, MuteScope.POST); // 不抛
    }
}
