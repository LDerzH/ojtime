package com.ojtime.web.coin;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.badge.BadgeService;
import com.ojtime.web.clazz.ClazzFeatureService;
import com.ojtime.web.coin.dto.AdminOrderPageVO;
import com.ojtime.web.coin.dto.AdminOrderVO;
import com.ojtime.web.coin.entity.ShopOrder;
import com.ojtime.web.coin.mapper.ShopGoodsMapper;
import com.ojtime.web.coin.mapper.ShopOrderMapper;
import com.ojtime.web.common.ResourceNotFoundException;
import com.ojtime.web.record.entity.User;
import com.ojtime.web.record.mapper.UserMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@link ShopService} 订单发放（核销）关键路径测试（Mockito，不连数据库）。
 *
 * <p>覆盖：发放状态守卫（仅 PENDING）、权限点 {@code coin.manage}、并发幂等（条件 UPDATE 失败）、
 * 不退币不扣币、管理端列表筛选与用户名解析。</p>
 */
class ShopOrderFulfillTest {

    private static final long ORDER_ID = 100L;
    private static final long USER_ID = 7L;
    private static final long GOODS_ID = 3L;

    private ShopGoodsMapper shopGoodsMapper;
    private ShopOrderMapper shopOrderMapper;
    private CoinService coinService;
    private UserMapper userMapper;
    private BadgeService badgeService;
    private ClazzFeatureService clazzFeatureService;
    private ShopService service;

    @BeforeEach
    void setUp() {
        // 单测无 Spring 容器：手动初始化实体表信息，否则 LambdaXxxWrapper 的列解析不可用
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), ShopOrder.class);
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), User.class);

        shopGoodsMapper = mock(ShopGoodsMapper.class);
        shopOrderMapper = mock(ShopOrderMapper.class);
        coinService = mock(CoinService.class);
        userMapper = mock(UserMapper.class);
        badgeService = mock(BadgeService.class);
        clazzFeatureService = mock(ClazzFeatureService.class);
        service = new ShopService(shopGoodsMapper, shopOrderMapper, coinService, userMapper,
                badgeService, new ObjectMapper(), clazzFeatureService,
                mock(com.ojtime.web.coin.mapper.GoodsCouponMapper.class),
                mock(org.springframework.context.ApplicationEventPublisher.class), mock(ShopClassCatalog.class));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    /** 以「教师（持有 coin.manage）」身份登录。 */
    private void loginTeacher() {
        login(Set.of(PermKeys.COIN_MANAGE));
    }

    private void login(Set<String> perms) {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(
                        new CurrentUser(1L, "teacher", 10, 0, perms), null, List.of()));
    }

    private static ShopOrder order(String status) {
        ShopOrder o = new ShopOrder();
        o.setId(ORDER_ID);
        o.setUserId(USER_ID);
        o.setGoodsId(GOODS_ID);
        o.setGoodsName("定制徽章");
        o.setPriceCost(50);
        o.setQuantity(2);
        o.setStatus(status);
        return o;
    }

    private static User user() {
        User u = new User();
        u.setId(USER_ID);
        u.setUsername("stu");
        return u;
    }

    // ------------------------------------------------------------------
    // 发放
    // ------------------------------------------------------------------

    @Test
    void 发放待处理订单_成功_置为已发放且不动金币() {
        loginTeacher();
        when(shopOrderMapper.selectById(ORDER_ID)).thenReturn(order(ShopService.ORDER_PENDING));
        when(shopOrderMapper.updateStatusIf(ORDER_ID, ShopService.ORDER_PENDING, ShopService.ORDER_DONE)).thenReturn(1);
        when(userMapper.selectById(USER_ID)).thenReturn(user());

        AdminOrderVO vo = service.fulfill(ORDER_ID);

        assertEquals(ShopService.ORDER_DONE, vo.getStatus());
        assertEquals("stu", vo.getUsername());
        verify(shopOrderMapper).updateStatusIf(ORDER_ID, ShopService.ORDER_PENDING, ShopService.ORDER_DONE);
        // 不退币、不扣币（钱在兑换时已扣）
        verify(coinService, never()).credit(any(), anyInt(), any(), any(), any());
        verify(coinService, never()).debit(any(), anyInt(), any(), any(), any());
        // 不碰商品 / 库存
        verify(shopGoodsMapper, never()).selectById(any());
        verify(shopGoodsMapper, never()).decrementStock(any(), anyInt());
        verify(shopGoodsMapper, never()).incrementStock(any(), anyInt());
    }

    @Test
    void 发放已发放订单_抛400且不再更新() {
        loginTeacher();
        when(shopOrderMapper.selectById(ORDER_ID)).thenReturn(order(ShopService.ORDER_DONE));

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> service.fulfill(ORDER_ID));
        assertEquals("该订单已发放，请勿重复操作", ex.getMessage());
        verify(shopOrderMapper, never()).updateStatusIf(any(), any(), any());
    }

    @Test
    void 发放已取消订单_抛400() {
        loginTeacher();
        when(shopOrderMapper.selectById(ORDER_ID)).thenReturn(order(ShopService.ORDER_CANCELLED));

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> service.fulfill(ORDER_ID));
        assertEquals("该订单已取消，无法发放", ex.getMessage());
        verify(shopOrderMapper, never()).updateStatusIf(any(), any(), any());
    }

    @Test
    void 发放不存在订单_抛404() {
        loginTeacher();
        when(shopOrderMapper.selectById(ORDER_ID)).thenReturn(null);

        assertThrows(ResourceNotFoundException.class, () -> service.fulfill(ORDER_ID));
    }

    @Test
    void 无权限发放_抛403且不查询订单() {
        login(Set.of()); // 学生档 / 无 coin.manage
        assertThrows(AccessDeniedException.class, () -> service.fulfill(ORDER_ID));
        verify(shopOrderMapper, never()).selectById(any());
        verify(shopOrderMapper, never()).updateStatusIf(any(), any(), any());
    }

    @Test
    void 并发状态下已被改动_条件更新失败_抛400() {
        loginTeacher();
        when(shopOrderMapper.selectById(ORDER_ID)).thenReturn(order(ShopService.ORDER_PENDING));
        // 读到 PENDING，但条件 UPDATE 影响 0 行（已被他人处理）
        when(shopOrderMapper.updateStatusIf(ORDER_ID, ShopService.ORDER_PENDING, ShopService.ORDER_DONE)).thenReturn(0);

        assertThrows(IllegalArgumentException.class, () -> service.fulfill(ORDER_ID));
    }

    @Test
    void 发放空id_抛400() {
        loginTeacher();
        assertThrows(IllegalArgumentException.class, () -> service.fulfill(null));
        verify(shopOrderMapper, never()).selectById(any());
    }

    // ------------------------------------------------------------------
    // 管理端列表
    // ------------------------------------------------------------------

    @Test
    void 管理端列表_解析用户名并分页() {
        loginTeacher();
        ShopOrder o1 = order(ShopService.ORDER_PENDING);
        ShopOrder o2 = order(ShopService.ORDER_DONE);
        o2.setId(101L);
        Page<ShopOrder> page = new Page<>(1, 20);
        page.setTotal(2);
        page.setRecords(List.of(o1, o2));
        when(shopOrderMapper.selectPage(any(), any())).thenReturn(page);
        when(userMapper.selectList(any())).thenReturn(List.of()); // keyword 命中用户名查询
        when(userMapper.selectBatchIds(any())).thenReturn(List.of(user()));

        AdminOrderPageVO vo = service.adminListOrders(null, "stu", null, null, 1, 20);

        assertEquals(2, vo.getTotal());
        assertEquals(2, vo.getItems().size());
        assertEquals("stu", vo.getItems().get(0).getUsername());
        assertEquals(USER_ID, vo.getItems().get(0).getUserId());
    }

    @Test
    void 管理端列表_无权限_抛403() {
        login(Set.of());
        assertThrows(AccessDeniedException.class,
                () -> service.adminListOrders(null, null, null, null, 1, 20));
        verify(shopOrderMapper, never()).selectPage(any(), any());
    }
}
