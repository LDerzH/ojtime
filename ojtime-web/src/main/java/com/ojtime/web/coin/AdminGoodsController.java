package com.ojtime.web.coin;

import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.coin.dto.AdjustRequest;
import com.ojtime.web.coin.dto.BatchAdjustRequest;
import com.ojtime.web.coin.dto.BatchAdjustResultVO;
import com.ojtime.web.coin.dto.GoodsCreateRequest;
import com.ojtime.web.coin.dto.GoodsUpdateRequest;
import com.ojtime.web.coin.dto.GoodsVO;
import com.ojtime.web.common.ApiResult;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 商城商品管理 + 哇点调整接口（阶段13）。
 *
 * <p>路径挂在 {@code /api/admin/**} 下，SecurityConfig 保证教师/管理员可进入；
 * 具体写操作再在 {@link ShopService} / {@link CoinService} 内校验教师及以上。</p>
 */
@RestController
@RequestMapping("/api/admin")
public class AdminGoodsController {

    private final ShopService shopService;
    private final CoinService coinService;
    private final ShopClassCatalog classCatalog;

    public AdminGoodsController(ShopService shopService, CoinService coinService, ShopClassCatalog classCatalog) {
        this.shopService = shopService;
        this.coinService = coinService;
        this.classCatalog = classCatalog;
    }

    @GetMapping("/goods/class-catalogs")
    public ApiResult<List<ShopClassCatalog.ClassOption>> classCatalogOptions() {
        return ApiResult.ok(classCatalog.classOptions());
    }

    @GetMapping("/goods/class-catalogs/{clazzId}")
    public ApiResult<ShopClassCatalog.Selection> classCatalog(@PathVariable long clazzId) {
        return ApiResult.ok(classCatalog.selection(clazzId));
    }

    @PutMapping("/goods/class-catalogs/{clazzId}")
    public ApiResult<ShopClassCatalog.Selection> saveClassCatalog(@PathVariable long clazzId,
                                                                  @RequestBody ShopClassCatalog.Selection selection) {
        return ApiResult.ok(classCatalog.save(clazzId, selection));
    }

    /** GET /api/admin/goods 商品全量列表（含未上架）。 */
    @GetMapping("/goods")
    public ApiResult<List<GoodsVO>> list() {
        return ApiResult.ok(shopService.adminList());
    }

    /**
     * POST /api/admin/shop/coupons 批量发放商品兑换券（福利券）。
     *
     * <p>持券学生兑换该商品时不扣哇点，券随即标记已用；订单取消时券自动归还。</p>
     */
    @PostMapping("/shop/coupons")
    public ApiResult<Map<String, Object>> grantCoupons(
            @RequestBody com.ojtime.web.coin.dto.GrantCouponRequest req) {
        int n = shopService.grantCoupons(req);
        return ApiResult.ok(Map.of("granted", n));
    }

    /** POST /api/admin/goods 创建商品。 */
    @PostMapping("/goods")
    public ApiResult<GoodsVO> create(@RequestBody GoodsCreateRequest req) {
        return ApiResult.ok(shopService.create(req));
    }

    /** PUT /api/admin/goods/{id} 更新商品。 */
    @PutMapping("/goods/{id}")
    public ApiResult<GoodsVO> update(@PathVariable Long id, @RequestBody GoodsUpdateRequest req) {
        return ApiResult.ok(shopService.update(id, req));
    }

    /** DELETE /api/admin/goods/{id} 删除商品。 */
    @DeleteMapping("/goods/{id}")
    public ApiResult<Void> delete(@PathVariable Long id) {
        shopService.delete(id);
        return ApiResult.ok(null);
    }

    /**
     * POST /api/admin/coin/adjust 管理员手动调整哇点（仅管理员）。
     *
     * <p>{@code countTotal=false} 用于补发 / 补偿 / 退款：余额照加，但不计入「累计获得」。</p>
     */
    @PostMapping("/coin/adjust")
    public ApiResult<Map<String, Long>> adjust(@RequestBody AdjustRequest req) {
        CurrentUser operator = AuthUtils.requireUser();
        long balanceAfter = coinService.adjust(req.getUserId(), req.getAmount(), req.getReason(),
                operator.id(), req.getCountTotal());
        return ApiResult.ok(Map.of("balance", balanceAfter));
    }

    /**
     * POST /api/admin/coin/batch 批量发币（教师/管理员）。
     *
     * <p>{@code countTotal=false} 用于补发 / 补偿 / 退款：余额照加，但不计入「累计获得」。</p>
     */
    @PostMapping("/coin/batch")
    public ApiResult<BatchAdjustResultVO> batch(@RequestBody BatchAdjustRequest req) {
        CurrentUser operator = AuthUtils.requireUser();
        boolean draft = Boolean.TRUE.equals(req.getDraft());
        return ApiResult.ok(coinService.batchAdjust(req.getCoins(), draft, operator.id(), req.getCountTotal()));
    }
}
