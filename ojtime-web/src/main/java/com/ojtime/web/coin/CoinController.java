package com.ojtime.web.coin;

import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.coin.dto.CoinMeVO;
import com.ojtime.web.coin.dto.CoinTransactionPageVO;
import com.ojtime.web.coin.dto.CheckinStatusVO;
import com.ojtime.web.coin.dto.GiftRequest;
import com.ojtime.web.coin.dto.GiftResultVO;
import com.ojtime.web.common.ApiResult;
import com.ojtime.web.setting.SystemSettingService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 哇点接口（阶段13/14）。
 */
@RestController
@RequestMapping("/api/coin")
public class CoinController {

    private final CoinService coinService;
    private final CheckinService checkinService;
    private final SystemSettingService systemSettingService;

    public CoinController(CoinService coinService,
                          CheckinService checkinService,
                          SystemSettingService systemSettingService) {
        this.coinService = coinService;
        this.checkinService = checkinService;
        this.systemSettingService = systemSettingService;
    }

    /** GET /api/coin/me 余额 + 累计 + 今日签到状态 + 互赠开关（需登录）。 */
    @GetMapping("/me")
    public ApiResult<CoinMeVO> me() {
        CurrentUser cu = AuthUtils.requireUser();
        CoinMeVO vo = new CoinMeVO();
        vo.setBalance(coinService.getBalance(cu.id()));
        vo.setTotal(coinService.getTotal(cu.id()));
        CheckinStatusVO st = checkinService.status(cu.id());
        vo.setTodayCheckedIn(st.isTodayCheckedIn());
        vo.setContinuous(st.getContinuous());
        vo.setGiftEnabled(systemSettingService.isGiftEnabled());
        return ApiResult.ok(vo);
    }

    /** GET /api/coin/transactions 我的流水（分页，需登录）。 */
    @GetMapping("/transactions")
    public ApiResult<CoinTransactionPageVO> transactions(@RequestParam(defaultValue = "1") long page,
                                                         @RequestParam(defaultValue = "20") long size,
                                                         @RequestParam(required = false) Long userId) {
        CurrentUser cu = AuthUtils.requireUser();
        Long target = cu.id();
        if (userId != null && !userId.equals(cu.id())) {
            // 看他人流水需 coin.overview
            if (!com.ojtime.web.auth.perm.PermissionService.has(cu, com.ojtime.web.auth.perm.PermKeys.COIN_OVERVIEW)) {
                throw new org.springframework.security.access.AccessDeniedException("无权限查看他人哇点记录");
            }
            target = userId;
        }
        return ApiResult.ok(coinService.listTransactions(target, page, size));
    }

    /** GET /api/coin/overview 全员哇点总览（需 coin.overview）。 */
    @GetMapping("/overview")
    public ApiResult<com.ojtime.web.coin.dto.CoinOverviewVO> overview(
            @RequestParam(defaultValue = "1") long page,
            @RequestParam(defaultValue = "20") long size,
            @RequestParam(required = false) String keyword) {
        return ApiResult.ok(coinService.overview(page, size, keyword));
    }

    /** POST /api/coin/gift 互赠哇点（登录，受系统开关控制）。 */
    @PostMapping("/gift")
    public ApiResult<GiftResultVO> gift(@RequestBody GiftRequest req) {
        CurrentUser cu = AuthUtils.requireUser();
        int amount = req.getAmount() == null ? 0 : req.getAmount();
        return ApiResult.ok(coinService.gift(cu.id(), req.getToUsername(), amount, req.getMessage()));
    }
}
