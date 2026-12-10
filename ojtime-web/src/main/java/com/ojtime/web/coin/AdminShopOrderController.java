package com.ojtime.web.coin;

import com.ojtime.web.coin.dto.AdminOrderPageVO;
import com.ojtime.web.coin.dto.AdminOrderVO;
import com.ojtime.web.coin.dto.BadgeRejectRequest;
import com.ojtime.web.common.ApiResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;

/**
 * 商城订单管理接口（阶段13 补全：发放 / 核销）。
 *
 * <p>路径挂在 {@code /api/admin/**} 下，SecurityConfig 保证教师/管理员可进入；
 * 具体权限点 {@code coin.manage} 在 {@link ShopService} 内校验（与商品管理一致）。</p>
 *
 * <p>学生侧「我的兑换记录」{@code GET /api/shop/orders} 保持不变，本组接口为管理端新增。</p>
 */
@RestController
@RequestMapping("/api/admin/shop/orders")
public class AdminShopOrderController {

    private final ShopService shopService;

    public AdminShopOrderController(ShopService shopService) {
        this.shopService = shopService;
    }

    /**
     * GET /api/admin/shop/orders 全部订单分页（id 降序）。
     *
     * <p>筛选（均可空）：{@code status}（PENDING/DONE/CANCELLED）、{@code keyword}
     * （模糊命中 用户名 / 商品名）、{@code from} / {@code to}（下单时间范围，ISO-8601，含边界）。</p>
     */
    @GetMapping
    public ApiResult<AdminOrderPageVO> list(@RequestParam(required = false) String status,
                                            @RequestParam(required = false) String keyword,
                                            @RequestParam(required = false) String from,
                                            @RequestParam(required = false) String to,
                                            @RequestParam(defaultValue = "1") long page,
                                            @RequestParam(defaultValue = "20") long size) {
        return ApiResult.ok(shopService.adminListOrders(status, keyword,
                parseTime(from), parseTime(to), page, size));
    }

    /** POST /api/admin/shop/orders/{id}/fulfill 发放订单（标记已处理，仅 PENDING）。 */
    @PostMapping("/{id}/fulfill")
    public ApiResult<AdminOrderVO> fulfill(@PathVariable Long id) {
        return ApiResult.ok(shopService.fulfill(id));
    }

    /**
     * POST /api/admin/shop/orders/{id}/approve-badge 定制徽章「审核通过」
     * （仅 badge_custom 且 PENDING_REVIEW）：生成专属徽章并授予，订单置 DONE。
     */
    @PostMapping("/{id}/approve-badge")
    public ApiResult<AdminOrderVO> approveBadge(@PathVariable Long id) {
        return ApiResult.ok(shopService.approveBadge(id));
    }

    /**
     * POST /api/admin/shop/orders/{id}/reject-badge 定制徽章「驳回」
     * （仅 badge_custom 且 PENDING_REVIEW）：退币 + 订单取消，体 { reason }。
     */
    @PostMapping("/{id}/reject-badge")
    public ApiResult<AdminOrderVO> rejectBadge(@PathVariable Long id,
                                               @RequestBody(required = false) BadgeRejectRequest req) {
        return ApiResult.ok(shopService.rejectBadge(id, req == null ? null : req.getReason()));
    }

    /** 解析时间参数：空 → null；支持带时区的 ISO-8601，或本地日期时间（按服务器时区）。 */
    private static OffsetDateTime parseTime(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String v = raw.trim();
        try {
            return OffsetDateTime.parse(v);
        } catch (Exception ignored) {
            // 退化到「本地日期时间」
        }
        try {
            return LocalDateTime.parse(v).atZone(ZoneId.systemDefault()).toOffsetDateTime();
        } catch (Exception e) {
            throw new IllegalArgumentException("时间格式非法（应为 ISO-8601）: " + raw);
        }
    }
}
