package com.ojtime.web.ai;

import com.ojtime.web.ai.entity.AiCreditBalance;
import com.ojtime.web.ai.mapper.AiCreditBalanceMapper;
import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.clazz.ClazzFeatureService;
import com.ojtime.web.coin.CoinService;
import com.ojtime.web.coin.dto.CoinMeVO;
import com.ojtime.web.coin.entity.ShopOrder;
import com.ojtime.web.coin.mapper.ShopOrderMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * AI 使用次数兑换服务（哇点换 AI 次数）。
 *
 * <p>规则（站长确认）：1 哇点 = 1 次；可自选次数（单次上限见 {@link #MAX_PER_EXCHANGE}）。
 * 兑换所得次数进入「额度池」（{@code ai_credit_balance}），跨天有效，与每日免费上限叠加。</p>
 *
 * <p>2026-10-07：兑换成功后额外写一条 {@code shop_order}（虚拟商品，{@code goods_id=0}），
 * 使兑换记录在商城「我的兑换记录」可见；与扣币 / 加额度同一事务，保证账目一致。</p>
 */
@Service
public class AiCreditExchangeService {

    /** 单次兑换上限（防止误操作一次买太多）。 */
    public static final int MAX_PER_EXCHANGE = 1000;

    /** 虚拟商品 id：AI 次数不是商城真实商品，{@code shop_order.goods_id} 无外键，用 0 占位。 */
    public static final long VIRTUAL_GOODS_ID_AI_CREDIT = 0L;

    /** 发放类型标识：AI 答疑次数（区别于 none / badge_auto / badge_custom）。 */
    public static final String GRANT_TYPE_AI_CREDIT = "ai_credit";

    /** 订单状态：已处理（兑换即完成，无需人工发放）。 */
    private static final String ORDER_DONE = "DONE";

    private final AiCreditBalanceMapper creditMapper;
    private final CoinService coinService;
    private final ShopOrderMapper shopOrderMapper;
    private final ClazzFeatureService clazzFeatureService;

    public AiCreditExchangeService(AiCreditBalanceMapper creditMapper,
                                   CoinService coinService,
                                   ShopOrderMapper shopOrderMapper,
                                   ClazzFeatureService clazzFeatureService) {
        this.creditMapper = creditMapper;
        this.coinService = coinService;
        this.shopOrderMapper = shopOrderMapper;
        this.clazzFeatureService = clazzFeatureService;
    }

    /** 当前用户额度池剩余次数。 */
    public int remaining(Long userId) {
        Integer r = creditMapper.selectRemaining(userId);
        return r == null ? 0 : r;
    }

    /**
     * 用哇点兑换 AI 次数。
     *
     * @param userId 用户
     * @param count  兑换次数（1 起，1 哇点 = 1 次）
     * @return 兑换后额度池剩余
     */
    @Transactional
    public int exchange(Long userId, int count) {
        // 153：与 /api/shop/** 一致——禁用班级的学生不得再兑换 AI 次数（教师/管理员放行）
        clazzFeatureService.requireShopEnabled();
        // 本班关闭 AI 答疑时同样不得再兑换次数（教师/管理员放行）
        clazzFeatureService.requireAiEnabled(AuthUtils.currentUser());
        if (count <= 0) {
            throw new IllegalArgumentException("兑换次数必须大于 0");
        }
        if (count > MAX_PER_EXCHANGE) {
            throw new IllegalArgumentException("单次最多兑换 " + MAX_PER_EXCHANGE + " 次");
        }
        // 扣哇点（余额不足会抛异常）；币种流水 reason 便于用户对账
        coinService.debit(userId, count, "兑换 AI 答疑次数 ×" + count, "AI_CREDIT", null);
        creditMapper.addCredit(userId, count);

        // 同步写一条商城订单，使兑换记录在商城「我的兑换记录」可见。
        // 与扣币 / 加额度同事务：PostgreSQL 中任一语句出错会中止整个事务，
        // 「失败放行」在本事务内不可靠；原子写入才能保证「扣了币必有记录」。
        ShopOrder order = new ShopOrder();
        order.setUserId(userId);
        order.setGoodsId(VIRTUAL_GOODS_ID_AI_CREDIT);
        order.setGoodsName("AI 答疑次数 ×" + count);
        order.setPriceCost(count);
        order.setQuantity(count);
        order.setStatus(ORDER_DONE);
        order.setGrantType(GRANT_TYPE_AI_CREDIT);
        shopOrderMapper.insert(order);

        return remaining(userId);
    }
}
