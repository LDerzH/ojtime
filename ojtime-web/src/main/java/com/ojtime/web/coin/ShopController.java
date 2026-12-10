package com.ojtime.web.coin;

import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.clazz.ClazzFeatureService;
import com.ojtime.web.coin.dto.CustomBadgeStyle;
import com.ojtime.web.coin.dto.ExchangeRequest;
import com.ojtime.web.coin.dto.GoodsVO;
import com.ojtime.web.coin.dto.OrderPageVO;
import com.ojtime.web.coin.dto.OrderVO;
import com.ojtime.web.common.ApiResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 商城接口（阶段13）。
 *
 * <p>商品列表公开可读（SecurityConfig permitAll）；兑换/订单需登录。</p>
 */
@RestController
@RequestMapping("/api/shop")
public class ShopController {

    private final ShopService shopService;
    private final ClazzFeatureService clazzFeatureService;

    public ShopController(ShopService shopService, ClazzFeatureService clazzFeatureService) {
        this.shopService = shopService;
        this.clazzFeatureService = clazzFeatureService;
    }

    /**
     * GET /api/shop/goods 已上架商品列表（公开）。
     *
     * <p>阶段68：匿名可读；若为「所在班级禁用商城」的登录学生 → 403（与其余商城接口一致）。</p>
     */
    @GetMapping("/goods")
    public ApiResult<List<GoodsVO>> goods() {
        clazzFeatureService.requireShopEnabled();
        return ApiResult.ok(shopService.listGoods());
    }

    /**
     * GET /api/shop/coupons/mine 我的可用兑换券（登录）。
     *
     * <p>持券兑换绑定商品时自动不扣哇点。</p>
     */
    @GetMapping("/coupons/mine")
    public ApiResult<List<com.ojtime.web.coin.dto.MyCouponVO>> myCoupons() {
        CurrentUser cu = AuthUtils.requireUser();
        return ApiResult.ok(shopService.myCoupons(cu.id()));
    }

    /** POST /api/shop/exchange 兑换（登录）。 */
    @PostMapping("/exchange")
    public ApiResult<OrderVO> exchange(@RequestBody ExchangeRequest req) {
        CurrentUser cu = AuthUtils.requireUser();
        return ApiResult.ok(shopService.exchange(cu.id(), req.getGoodsId(), req.getQuantity()));
    }

    /** GET /api/shop/orders 我的兑换记录（登录，分页）。 */
    @GetMapping("/orders")
    public ApiResult<OrderPageVO> orders(@RequestParam(defaultValue = "1") long page,
                                         @RequestParam(defaultValue = "20") long size) {
        CurrentUser cu = AuthUtils.requireUser();
        return ApiResult.ok(shopService.listOrders(cu.id(), page, size));
    }

    /** POST /api/shop/orders/{id}/cancel 取消订单（登录，仅本人待处理订单）。 */
    @PostMapping("/orders/{id}/cancel")
    public ApiResult<OrderVO> cancel(@PathVariable Long id) {
        CurrentUser cu = AuthUtils.requireUser();
        return ApiResult.ok(shopService.cancel(cu.id(), id));
    }

    /**
     * POST /api/shop/orders/{id}/custom 提交 / 修改「专属定制徽章」的自定义内容
     * （登录，仅本人、仅待审核的定制订单）。
     */
    @PostMapping("/orders/{id}/custom")
    public ApiResult<OrderVO> submitCustom(@PathVariable Long id,
                                           @RequestBody CustomBadgeStyle req) {
        CurrentUser cu = AuthUtils.requireUser();
        return ApiResult.ok(shopService.submitCustom(cu.id(), id, req));
    }
}
