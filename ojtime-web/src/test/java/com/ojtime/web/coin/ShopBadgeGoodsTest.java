package com.ojtime.web.coin;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.badge.BadgeService;
import com.ojtime.web.clazz.ClazzFeatureService;
import com.ojtime.web.coin.dto.AdminOrderVO;
import com.ojtime.web.coin.dto.CustomBadgeStyle;
import com.ojtime.web.coin.dto.OrderVO;
import com.ojtime.web.coin.entity.ShopGoods;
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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@link ShopService} 「徽章类商品」关键路径测试（阶段60，Mockito，不连数据库）。
 *
 * <p>覆盖：兑换分流（none / badge_auto / badge_custom）、自动发徽章（兑换即发、幂等）、
 * 定制内容提交、审核通过（生成专属徽章 + 授予）、驳回（退币 + 取消）、权限校验。</p>
 */
class ShopBadgeGoodsTest {

    private static final long ORDER_ID = 200L;
    private static final long USER_ID = 7L;
    private static final long GOODS_ID = 4L;

    private ShopGoodsMapper shopGoodsMapper;
    private ShopOrderMapper shopOrderMapper;
    private CoinService coinService;
    private UserMapper userMapper;
    private BadgeService badgeService;
    private ClazzFeatureService clazzFeatureService;
    private ShopService service;
    private ShopClassCatalog classCatalog;

    @BeforeEach
    void setUp() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), ShopOrder.class);
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), ShopGoods.class);
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), User.class);

        shopGoodsMapper = mock(ShopGoodsMapper.class);
        shopOrderMapper = mock(ShopOrderMapper.class);
        coinService = mock(CoinService.class);
        userMapper = mock(UserMapper.class);
        badgeService = mock(BadgeService.class);
        clazzFeatureService = mock(ClazzFeatureService.class);
        classCatalog = mock(ShopClassCatalog.class);
        service = new ShopService(shopGoodsMapper, shopOrderMapper, coinService, userMapper,
                badgeService, new ObjectMapper(), clazzFeatureService,
                mock(com.ojtime.web.coin.mapper.GoodsCouponMapper.class),
                mock(org.springframework.context.ApplicationEventPublisher.class), classCatalog);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private void loginTeacher() {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(
                        new CurrentUser(1L, "teacher", 10, 0, Set.of(PermKeys.COIN_MANAGE)), null, List.of()));
    }

    /** 已登录但无 coin.manage 权限（应抛 AccessDeniedException）。 */
    private void loginNoPerm() {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(
                        new CurrentUser(9L, "student", 0, 0, Set.of()), null, List.of()));
    }

    private static ShopGoods goods(String grantType, String badgeKey) {
        ShopGoods g = new ShopGoods();
        g.setId(GOODS_ID);
        g.setName("测试商品");
        g.setPrice(50);
        g.setStock(-1L);
        g.setIsPublished(true);
        g.setGrantType(grantType);
        g.setBadgeKey(badgeKey);
        return g;
    }

    private static ShopOrder order(String status, String grantType, String grantStatus) {
        ShopOrder o = new ShopOrder();
        o.setId(ORDER_ID);
        o.setUserId(USER_ID);
        o.setGoodsId(GOODS_ID);
        o.setGoodsName("专属定制徽章");
        o.setPriceCost(50);
        o.setQuantity(1);
        o.setStatus(status);
        o.setGrantType(grantType);
        o.setGrantStatus(grantStatus);
        return o;
    }

    private static User user() {
        User u = new User();
        u.setId(USER_ID);
        u.setUsername("stu");
        return u;
    }

    private static CustomBadgeStyle style() {
        CustomBadgeStyle s = new CustomBadgeStyle();
        s.setName("我的专属");
        s.setIcon("Star");
        s.setFontSize(20);
        s.setBold(true);
        s.setBgColor("#409EFF");
        s.setTextColor("#ffffff");
        s.setDescription("定制徽章");
        return s;
    }

    // ------------------------------------------------------------------
    // 兑换分流
    // ------------------------------------------------------------------

    @Test
    void 商品未开放时兑换在扣币和扣库存前失败() {
        when(classCatalog.allowedGoods(USER_ID)).thenReturn(java.util.Optional.of(Set.of(GOODS_ID + 1)));
        assertThrows(com.ojtime.web.common.ResourceNotFoundException.class,
                () -> service.exchange(USER_ID, GOODS_ID, 1));
        verifyNoInteractions(shopGoodsMapper, coinService, shopOrderMapper);
    }

    @Test
    void 兑换普通商品_订单待处理_不发徽章() {
        when(shopGoodsMapper.selectById(GOODS_ID)).thenReturn(goods(ShopService.GRANT_NONE, null));

        OrderVO vo = service.exchange(USER_ID, GOODS_ID, 1);

        assertEquals(ShopService.ORDER_PENDING, vo.getStatus());
        assertEquals(ShopService.GRANT_NONE, vo.getGrantType());
        verify(badgeService, never()).grantToUser(any(), any());
    }

    @Test
    void 兑换指定徽章商品_立即自动发放_订单已完成() {
        when(shopGoodsMapper.selectById(GOODS_ID)).thenReturn(goods(ShopService.GRANT_BADGE_AUTO, "init_badge"));
        when(badgeService.badgeExists("init_badge")).thenReturn(true);
        when(badgeService.grantToUser(USER_ID, "init_badge")).thenReturn(true);

        OrderVO vo = service.exchange(USER_ID, GOODS_ID, 1);

        assertEquals(ShopService.ORDER_DONE, vo.getStatus());
        assertEquals(ShopService.GRANT_BADGE_AUTO, vo.getGrantType());
        verify(badgeService).grantToUser(USER_ID, "init_badge");
        // 仍按商品价扣币
        verify(coinService).debit(eq(USER_ID), eq(50), any(), eq("GOODS"), eq(GOODS_ID));
    }

    @Test
    void 兑换指定徽章商品_徽章不存在_抛400且不扣币() {
        when(shopGoodsMapper.selectById(GOODS_ID)).thenReturn(goods(ShopService.GRANT_BADGE_AUTO, "missing"));
        when(badgeService.badgeExists("missing")).thenReturn(false);

        assertThrows(IllegalArgumentException.class, () -> service.exchange(USER_ID, GOODS_ID, 1));
        verify(coinService, never()).debit(any(), anyInt(), any(), any(), any());
        verify(badgeService, never()).grantToUser(any(), any());
    }

    @Test
    void 兑换定制徽章商品_订单待处理且待审核() {
        when(shopGoodsMapper.selectById(GOODS_ID))
                .thenReturn(goods(ShopService.GRANT_BADGE_CUSTOM, null));

        OrderVO vo = service.exchange(USER_ID, GOODS_ID, 1);

        assertEquals(ShopService.ORDER_PENDING, vo.getStatus());
        assertEquals(ShopService.GRANT_STATUS_PENDING_REVIEW, vo.getGrantStatus());
        verify(badgeService, never()).grantToUser(any(), any());
    }

    // ------------------------------------------------------------------
    // 学生提交定制内容
    // ------------------------------------------------------------------

    @Test
    void 提交定制内容_成功写入并回显() {
        when(shopOrderMapper.selectById(ORDER_ID))
                .thenReturn(order(ShopService.ORDER_PENDING, ShopService.GRANT_BADGE_CUSTOM,
                        ShopService.GRANT_STATUS_PENDING_REVIEW));
        when(shopOrderMapper.updateCustomStyleIf(eq(ORDER_ID), eq(USER_ID), any())).thenReturn(1);

        OrderVO vo = service.submitCustom(USER_ID, ORDER_ID, style());

        assertNotNull(vo.getCustomStyle());
        assertEquals("我的专属", vo.getCustomStyle().getName());
        verify(shopOrderMapper).updateCustomStyleIf(eq(ORDER_ID), eq(USER_ID), any());
    }

    @Test
    void 提交定制内容_非本人_抛403() {
        ShopOrder o = order(ShopService.ORDER_PENDING, ShopService.GRANT_BADGE_CUSTOM,
                ShopService.GRANT_STATUS_PENDING_REVIEW);
        o.setUserId(999L);
        when(shopOrderMapper.selectById(ORDER_ID)).thenReturn(o);

        assertThrows(AccessDeniedException.class, () -> service.submitCustom(USER_ID, ORDER_ID, style()));
        verify(shopOrderMapper, never()).updateCustomStyleIf(any(), any(), any());
    }

    @Test
    void 提交定制内容_非定制订单_抛400() {
        when(shopOrderMapper.selectById(ORDER_ID))
                .thenReturn(order(ShopService.ORDER_PENDING, ShopService.GRANT_NONE, null));

        assertThrows(IllegalArgumentException.class, () -> service.submitCustom(USER_ID, ORDER_ID, style()));
    }

    @Test
    void 提交定制内容_名称缺失_抛400() {
        when(shopOrderMapper.selectById(ORDER_ID))
                .thenReturn(order(ShopService.ORDER_PENDING, ShopService.GRANT_BADGE_CUSTOM,
                        ShopService.GRANT_STATUS_PENDING_REVIEW));

        CustomBadgeStyle bad = style();
        bad.setName("  ");
        assertThrows(IllegalArgumentException.class, () -> service.submitCustom(USER_ID, ORDER_ID, bad));
        verify(shopOrderMapper, never()).updateCustomStyleIf(any(), any(), any());
    }

    // ------------------------------------------------------------------
    // 审核通过
    // ------------------------------------------------------------------

    @Test
    void 审核通过_生成专属徽章并授予_订单完成() {
        loginTeacher();
        ShopOrder o = order(ShopService.ORDER_PENDING, ShopService.GRANT_BADGE_CUSTOM,
                ShopService.GRANT_STATUS_PENDING_REVIEW);
        o.setCustomStyle("{\"name\":\"我的专属\",\"icon\":\"Star\",\"fontSize\":20,\"bold\":true,"
                + "\"bgColor\":\"#409EFF\",\"textColor\":\"#ffffff\",\"description\":\"定制\"}");
        when(shopOrderMapper.selectById(ORDER_ID)).thenReturn(o);
        when(shopOrderMapper.approveBadgeIf(eq(ORDER_ID), eq(ShopService.GRANT_STATUS_PENDING_REVIEW),
                eq(ShopService.ORDER_DONE), eq(ShopService.GRANT_STATUS_APPROVED), eq(1L))).thenReturn(1);
        when(badgeService.createCustomBadgeIfAbsent(eq("custom_" + ORDER_ID), eq("我的专属"), any(),
                eq("Star"), eq("#409EFF"), eq("#ffffff"), eq(20), eq(true), any())).thenReturn(true);
        when(badgeService.grantToUser(USER_ID, "custom_" + ORDER_ID)).thenReturn(true);
        when(userMapper.selectById(USER_ID)).thenReturn(user());

        AdminOrderVO vo = service.approveBadge(ORDER_ID);

        assertEquals(ShopService.ORDER_DONE, vo.getStatus());
        assertEquals(ShopService.GRANT_STATUS_APPROVED, vo.getGrantStatus());
        verify(badgeService).createCustomBadgeIfAbsent(any(), any(), any(), any(), any(), any(), any(), any(), any());
        verify(badgeService).grantToUser(USER_ID, "custom_" + ORDER_ID);
    }

    @Test
    void 审核通过_非待审核_抛400() {
        loginTeacher();
        when(shopOrderMapper.selectById(ORDER_ID))
                .thenReturn(order(ShopService.ORDER_DONE, ShopService.GRANT_BADGE_CUSTOM,
                        ShopService.GRANT_STATUS_APPROVED));

        assertThrows(IllegalArgumentException.class, () -> service.approveBadge(ORDER_ID));
        verify(badgeService, never()).grantToUser(any(), any());
    }

    @Test
    void 审核通过_重复处理_原子更新失败_抛400() {
        loginTeacher();
        ShopOrder o = order(ShopService.ORDER_PENDING, ShopService.GRANT_BADGE_CUSTOM,
                ShopService.GRANT_STATUS_PENDING_REVIEW);
        o.setCustomStyle("{\"name\":\"我的专属\"}");
        when(shopOrderMapper.selectById(ORDER_ID)).thenReturn(o);
        when(shopOrderMapper.approveBadgeIf(any(), any(), any(), any(), any())).thenReturn(0);

        assertThrows(IllegalArgumentException.class, () -> service.approveBadge(ORDER_ID));
        verify(badgeService, never()).createCustomBadgeIfAbsent(any(), any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void 审核通过_无权限_抛403() {
        loginNoPerm();
        assertThrows(AccessDeniedException.class, () -> service.approveBadge(ORDER_ID));
        verify(shopOrderMapper, never()).approveBadgeIf(any(), any(), any(), any(), any());
    }

    // ------------------------------------------------------------------
    // 驳回
    // ------------------------------------------------------------------

    @Test
    void 驳回_退币并取消订单() {
        loginTeacher();
        ShopOrder o = order(ShopService.ORDER_PENDING, ShopService.GRANT_BADGE_CUSTOM,
                ShopService.GRANT_STATUS_PENDING_REVIEW);
        when(shopOrderMapper.selectById(ORDER_ID)).thenReturn(o);
        when(shopOrderMapper.rejectBadgeIf(eq(ORDER_ID), eq(ShopService.GRANT_STATUS_PENDING_REVIEW),
                eq(ShopService.ORDER_CANCELLED), eq(ShopService.GRANT_STATUS_REJECTED), eq("不符合要求"), eq(1L)))
                .thenReturn(1);
        when(shopGoodsMapper.selectById(GOODS_ID)).thenReturn(goods(ShopService.GRANT_BADGE_CUSTOM, null));
        when(userMapper.selectById(USER_ID)).thenReturn(user());

        AdminOrderVO vo = service.rejectBadge(ORDER_ID, "不符合要求");

        assertEquals(ShopService.ORDER_CANCELLED, vo.getStatus());
        assertEquals(ShopService.GRANT_STATUS_REJECTED, vo.getGrantStatus());
        assertEquals("不符合要求", vo.getRejectReason());
        // 退币（实付金额原路退回）
        verify(coinService).credit(eq(USER_ID), eq(50), any(), eq("GOODS"), eq(GOODS_ID));
        // 无限库存商品不回补
        verify(shopGoodsMapper, never()).incrementStock(any(), anyInt());
    }

    @Test
    void 驳回_理由为空_抛400() {
        loginTeacher();
        when(shopOrderMapper.selectById(ORDER_ID))
                .thenReturn(order(ShopService.ORDER_PENDING, ShopService.GRANT_BADGE_CUSTOM,
                        ShopService.GRANT_STATUS_PENDING_REVIEW));

        assertThrows(IllegalArgumentException.class, () -> service.rejectBadge(ORDER_ID, "  "));
        verify(coinService, never()).credit(any(), anyInt(), any(), any(), any());
        verify(shopOrderMapper, never()).rejectBadgeIf(any(), any(), any(), any(), any(), any());
    }

    @Test
    void 驳回_非定制订单_抛400() {
        loginTeacher();
        when(shopOrderMapper.selectById(ORDER_ID))
                .thenReturn(order(ShopService.ORDER_PENDING, ShopService.GRANT_NONE, null));

        assertThrows(IllegalArgumentException.class, () -> service.rejectBadge(ORDER_ID, "原因"));
    }

    @Test
    void 驳回_无权限_抛403() {
        loginNoPerm();
        assertThrows(AccessDeniedException.class, () -> service.rejectBadge(ORDER_ID, "原因"));
        verify(shopOrderMapper, never()).rejectBadgeIf(any(), any(), any(), any(), any(), any());
    }

    @Test
    void 订单不存在_审核通过_抛404() {
        loginTeacher();
        when(shopOrderMapper.selectById(ORDER_ID)).thenReturn(null);
        assertThrows(ResourceNotFoundException.class, () -> service.approveBadge(ORDER_ID));
    }
}
