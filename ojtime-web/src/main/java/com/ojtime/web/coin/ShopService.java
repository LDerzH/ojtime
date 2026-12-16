package com.ojtime.web.coin;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ojtime.web.audit.Audit;
import com.ojtime.web.audit.AuditContext;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.badge.BadgeService;
import com.ojtime.web.clazz.ClazzFeatureService;
import com.ojtime.web.coin.dto.AdminOrderPageVO;
import com.ojtime.web.coin.dto.AdminOrderVO;
import com.ojtime.web.coin.dto.CustomBadgeStyle;
import com.ojtime.web.coin.dto.GoodsCreateRequest;
import com.ojtime.web.coin.dto.GoodsUpdateRequest;
import com.ojtime.web.coin.dto.GoodsVO;
import com.ojtime.web.coin.dto.OrderPageVO;
import com.ojtime.web.coin.dto.OrderVO;
import com.ojtime.web.coin.entity.GoodsCoupon;
import com.ojtime.web.coin.entity.ShopGoods;
import com.ojtime.web.coin.entity.ShopOrder;
import com.ojtime.web.coin.mapper.ShopGoodsMapper;
import com.ojtime.web.coin.mapper.ShopOrderMapper;
import com.ojtime.web.common.ResourceNotFoundException;
import com.ojtime.web.record.entity.User;
import com.ojtime.web.record.mapper.UserMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 商城服务：商品列表、兑换（扣币 + 减库存 + 写订单 + 流水）、订单查询、管理员商品 CRUD，
 * 以及「徽章类商品」的发放分流与「专属定制徽章」审核（阶段60）。
 *
 * <p><b>发放类型</b>（{@code shop_goods.grant_type}）：</p>
 * <ul>
 *   <li>{@code none}：普通商品，兑换后订单 {@code PENDING}，等待人工发放（行为同早期版本）。</li>
 *   <li>{@code badge_auto}：指定徽章，扣币后<b>立即</b>授予 {@code badge_key} 徽章，订单直接 {@code DONE}
 *       （{@code user_badge} 唯一约束保证幂等，同一订单只会发一次）。</li>
 *   <li>{@code badge_custom}：专属定制徽章，扣币后订单 {@code PENDING} + {@code grant_status=PENDING_REVIEW}；
 *       学生提交自定义内容 → 管理员「通过」（生成专属徽章并授予）或「驳回」（退币 + 订单取消）。</li>
 * </ul>
 */
@Service
public class ShopService {

    private static final Logger log = LoggerFactory.getLogger(ShopService.class);

    private static final int MAX_NAME_LENGTH = 100;

    /** 订单状态：待处理（兑换后等待教师发放，可取消） */
    public static final String ORDER_PENDING = "PENDING";
    /** 订单状态：已处理（教师已发放，不可取消） */
    public static final String ORDER_DONE = "DONE";
    /** 订单状态：已取消（学生主动取消 / 定制驳回，已退款） */
    public static final String ORDER_CANCELLED = "CANCELLED";

    // ---------------- 发放类型（阶段60） ----------------
    /** 普通商品（人工发放） */
    public static final String GRANT_NONE = "none";
    /** 指定徽章，兑换即自动发放 */
    public static final String GRANT_BADGE_AUTO = "badge_auto";
    /** 专属定制徽章，需管理员审核 */
    public static final String GRANT_BADGE_CUSTOM = "badge_custom";
    private static final Set<String> GRANT_TYPES = Set.of(GRANT_NONE, GRANT_BADGE_AUTO, GRANT_BADGE_CUSTOM);

    // ---------------- 定制徽章审核状态（阶段60，仅 badge_custom） ----------------
    /** 待审核（学生已兑换，等待提交 / 审核） */
    public static final String GRANT_STATUS_PENDING_REVIEW = "PENDING_REVIEW";
    /** 审核通过（已生成并授予专属徽章） */
    public static final String GRANT_STATUS_APPROVED = "APPROVED";
    /** 已驳回（退币 + 订单取消） */
    public static final String GRANT_STATUS_REJECTED = "REJECTED";

    /** 定制徽章名称最大长度 */
    private static final int MAX_CUSTOM_NAME_LENGTH = 32;
    /** 定制徽章描述最大长度 */
    private static final int MAX_CUSTOM_DESC_LENGTH = 255;
    /** 定制徽章 sort（排在所有徽章末尾） */
    private static final int CUSTOM_BADGE_SORT = 1000;

    /** 颜色：#RGB / #RRGGBB */
    private static final Pattern COLOR_PATTERN = Pattern.compile("^#([0-9a-fA-F]{3}|[0-9a-fA-F]{6})$");

    private final ShopGoodsMapper shopGoodsMapper;
    private final ShopClassCatalog classCatalog;
    private final ApplicationEventPublisher events;
    private final ShopOrderMapper shopOrderMapper;
    private final CoinService coinService;
    private final UserMapper userMapper;
    private final BadgeService badgeService;
    private final ObjectMapper objectMapper;
    /** 班级功能开关（阶段68）：商城被所在班级禁用 → 403。 */
    private final ClazzFeatureService clazzFeatureService;
    /** 商品兑换券（福利券）：持券兑换绑定商品不扣哇点。 */
    private final com.ojtime.web.coin.mapper.GoodsCouponMapper goodsCouponMapper;

    public ShopService(ShopGoodsMapper shopGoodsMapper,
                       ShopOrderMapper shopOrderMapper,
                       CoinService coinService,
                       UserMapper userMapper,
                       BadgeService badgeService,
                       ObjectMapper objectMapper,
                       ClazzFeatureService clazzFeatureService,
                       com.ojtime.web.coin.mapper.GoodsCouponMapper goodsCouponMapper,
                       ApplicationEventPublisher events, ShopClassCatalog classCatalog) {
        this.shopGoodsMapper = shopGoodsMapper;
        this.shopOrderMapper = shopOrderMapper;
        this.coinService = coinService;
        this.userMapper = userMapper;
        this.badgeService = badgeService;
        this.objectMapper = objectMapper;
        this.clazzFeatureService = clazzFeatureService;
        this.goodsCouponMapper = goodsCouponMapper;
        this.events = events;
        this.classCatalog = classCatalog;
    }

    // ------------------------------------------------------------------
    // 公开 / 登录读
    // ------------------------------------------------------------------

    /** 已上架商品列表（id 升序）。 */
    public List<GoodsVO> listGoods() {
        LambdaQueryWrapper<ShopGoods> qw = new LambdaQueryWrapper<>();
        qw.eq(ShopGoods::getIsPublished, true).orderByAsc(ShopGoods::getId);
        CurrentUser viewer = AuthUtils.currentUser();
        var allowed = classCatalog.allowedGoods(viewer == null ? null : viewer.id());
        if (allowed.isPresent()) {
            if (allowed.get().isEmpty()) return List.of();
            qw.in(ShopGoods::getId, allowed.get());
        }
        return shopGoodsMapper.selectList(qw).stream().map(this::toGoodsVO).toList();
    }

    // ------------------------------------------------------------------
    // 兑换
    // ------------------------------------------------------------------

    /**
     * 兑换：校验发布/库存/余额 → 扣币 + 减库存 + 写订单 + 流水（同一事务）。
     *
     * <p>按商品 {@code grant_type} 分流：{@code badge_auto} 兑换即发（订单直接 DONE）；
     * {@code badge_custom} 订单 PENDING + 待审核；{@code none} 与现状一致（订单 PENDING 等人工发放）。</p>
     */
    @Audit(action = "order.exchange", targetType = "goods", idArg = 1)
    @Transactional
    public OrderVO exchange(Long userId, Long goodsId, Integer quantity) {
        // 阶段68：所在班级禁用商城 → 403（服务端硬校验，不依赖前端显隐）
        clazzFeatureService.requireShopEnabled();
        if (goodsId == null) {
            throw new IllegalArgumentException("请选择要兑换的商品");
        }
        int qty = quantity == null ? 1 : quantity;
        if (qty < 1) {
            throw new IllegalArgumentException("兑换数量至少为 1");
        }

        if (classCatalog.allowedGoods(userId).filter(ids -> !ids.contains(goodsId)).isPresent()) {
            throw new ResourceNotFoundException("该商品未对你开放兑换");
        }

        ShopGoods goods = shopGoodsMapper.selectById(goodsId);
        if (goods == null || !Boolean.TRUE.equals(goods.getIsPublished())) {
            throw new ResourceNotFoundException("商品不存在或已下架: id=" + goodsId);
        }

        int price = goods.getPrice() == null ? 0 : goods.getPrice();
        if (price < 0) {
            throw new IllegalArgumentException("商品价格配置错误");
        }
        int cost = price * qty;

        String grantType = normalizeGrantType(goods.getGrantType());
        // badge_auto：先校验徽章存在（避免扣币后才发现配置错误）
        if (GRANT_BADGE_AUTO.equals(grantType) && !badgeService.badgeExists(goods.getBadgeKey())) {
            throw new IllegalArgumentException("该商品关联的徽章不存在，请联系管理员");
        }

        // 有限库存：原子扣减（防超卖）
        long stock = goods.getStock() == null ? -1L : goods.getStock();
        if (stock >= 0) {
            int dec = shopGoodsMapper.decrementStock(goodsId, qty);
            if (dec == 0) {
                throw new IllegalArgumentException("库存不足");
            }
        }

        // 扣币（余额不足抛异常）
        // 阶段：福利券——若该生持有本商品的可用券，则优先用券，订单实扣为 0。
        // 一次兑换只用一张券，且仅限 quantity=1（券语义是「免费消费一次」）。
        boolean usedCoupon = false;
        if (qty == 1) {
            int claimed = goodsCouponMapper.claimOne(userId, goodsId);
            if (claimed > 0) {
                usedCoupon = true;
            }
        }
        int payable = usedCoupon ? 0 : cost;
        if (payable > 0) {
            coinService.debit(userId, payable, "商城兑换：" + goods.getName(), "GOODS", goodsId);
        }

        ShopOrder order = new ShopOrder();
        order.setUserId(userId);
        order.setGoodsId(goodsId);
        order.setGoodsName(goods.getName());
        order.setPriceCost(payable);
        order.setQuantity(qty);
        order.setGrantType(grantType);
        if (GRANT_BADGE_AUTO.equals(grantType)) {
            // 兑换即发：订单直接置为已处理
            order.setStatus(ORDER_DONE);
        } else if (GRANT_BADGE_CUSTOM.equals(grantType)) {
            // 专属定制：订单待处理 + 待审核
            order.setStatus(ORDER_PENDING);
            order.setGrantStatus(GRANT_STATUS_PENDING_REVIEW);
        } else {
            order.setStatus(ORDER_PENDING);
        }
        shopOrderMapper.insert(order);

        // 用券：插入订单拿到 id 后回写券的 used_order_id，供取消订单时归还
        if (usedCoupon) {
            goodsCouponMapper.bindOrder(userId, goodsId, order.getId());
        }

        // badge_auto：立即授予徽章（幂等，同一订单只发一次）
        if (GRANT_BADGE_AUTO.equals(grantType)) {
            badgeService.grantToUser(userId, goods.getBadgeKey());
        } else {
            events.publishEvent(new ShopExchangeNotifier.PendingOrder(order.getId(), userId, goods.getName(), qty));
        }

        return toOrderVO(order);
    }

    /**
     * 学生提交 / 修改「专属定制徽章」的自定义内容（仅本人、仅待审核的定制订单）。
     *
     * <p>审核通过 / 驳回后不可再修改。</p>
     */
    @Audit(action = "order.custom.submit", targetType = "order", idArg = 1)
    @Transactional
    public OrderVO submitCustom(Long userId, Long orderId, CustomBadgeStyle raw) {
        clazzFeatureService.requireShopEnabled();
        if (orderId == null) {
            throw new IllegalArgumentException("请选择要提交的订单");
        }
        ShopOrder order = shopOrderMapper.selectById(orderId);
        if (order == null) {
            throw new ResourceNotFoundException("订单不存在: id=" + orderId);
        }
        if (!userId.equals(order.getUserId())) {
            throw new AccessDeniedException("只能为自己的订单提交定制内容");
        }
        if (!GRANT_BADGE_CUSTOM.equals(normalizeGrantType(order.getGrantType()))) {
            throw new IllegalArgumentException("该订单不是定制徽章订单");
        }
        if (!GRANT_STATUS_PENDING_REVIEW.equals(order.getGrantStatus())) {
            throw new IllegalArgumentException("该订单已审核，无法再修改定制内容");
        }
        if (!ORDER_PENDING.equals(order.getStatus())) {
            throw new IllegalArgumentException("该订单当前状态不可提交定制内容");
        }

        CustomBadgeStyle style = normalizeCustomStyle(raw);
        String json = serializeCustomStyle(style);
        int updated = shopOrderMapper.updateCustomStyleIf(orderId, userId, json);
        if (updated == 0) {
            throw new IllegalArgumentException("该订单当前状态不可提交定制内容（可能已被处理）");
        }
        order.setCustomStyle(json);
        return toOrderVO(order);
    }

    /**
     * 取消订单（仅本人、仅待处理状态）：退币 + 回补库存 + 标记 CANCELLED。
     *
     * <p>注意：{@code badge_auto} 订单兑换时即为 {@code DONE}，不可取消；定制徽章订单在审核前可取消。</p>
     */
    @Audit(action = "order.cancel", targetType = "order", idArg = 1)
    @Transactional
    public OrderVO cancel(Long userId, Long orderId) {
        clazzFeatureService.requireShopEnabled();
        if (orderId == null) {
            throw new IllegalArgumentException("请选择要取消的订单");
        }
        ShopOrder order = shopOrderMapper.selectById(orderId);
        if (order == null) {
            throw new ResourceNotFoundException("订单不存在: id=" + orderId);
        }
        if (!userId.equals(order.getUserId())) {
            throw new AccessDeniedException("只能取消自己的订单");
        }
        if (!ORDER_PENDING.equals(order.getStatus())) {
            throw new IllegalArgumentException("该订单当前状态不可取消");
        }

        // 退币（实付金额原路退回）
        int cost = order.getPriceCost() == null ? 0 : order.getPriceCost();
        if (cost > 0) {
            coinService.credit(userId, cost, "取消兑换退款：" + order.getGoodsName(), "GOODS", order.getGoodsId());
        }

        // 回补库存（仅有限库存商品；无限库存商品回补会破坏 -1 语义，故先判断）
        restoreStock(order.getGoodsId(), order.getQuantity());

        // 归还福利券：若这单用了券（price_cost=0），取消后券恢复可用
        goodsCouponMapper.releaseByOrder(orderId);

        // 标记取消
        order.setStatus(ORDER_CANCELLED);
        shopOrderMapper.updateById(order);
        return toOrderVO(order);
    }

    /** 我的兑换记录（id 降序分页）。 */
    public OrderPageVO listOrders(Long userId, long page, long size) {
        clazzFeatureService.requireShopEnabled();
        long p = Math.max(1, page);
        long s = Math.min(Math.max(1, size), 100);

        LambdaQueryWrapper<ShopOrder> qw = new LambdaQueryWrapper<>();
        qw.eq(ShopOrder::getUserId, userId).orderByDesc(ShopOrder::getId);
        Page<ShopOrder> result = shopOrderMapper.selectPage(new Page<>(p, s), qw);

        OrderPageVO vo = new OrderPageVO();
        vo.setTotal(result.getTotal());
        vo.setPage(result.getCurrent());
        vo.setSize(result.getSize());
        for (ShopOrder o : result.getRecords()) {
            vo.getItems().add(toOrderVO(o));
        }
        return vo;
    }

    // ------------------------------------------------------------------
    // 管理
    // ------------------------------------------------------------------

    /** 管理员商品全量列表（含未上架，id 升序）。 */
    public List<GoodsVO> adminList() {
        requireTeacherOrAbove();
        LambdaQueryWrapper<ShopGoods> qw = new LambdaQueryWrapper<>();
        qw.orderByAsc(ShopGoods::getId);
        return shopGoodsMapper.selectList(qw).stream().map(this::toGoodsVO).toList();
    }

    // ------------------------------------------------------------------
    // 管理：订单列表 / 发放（核销）
    // ------------------------------------------------------------------

    /**
     * 管理端：全部订单分页（id 降序）。
     *
     * <p>筛选：{@code status}（PENDING/DONE/CANCELLED，大小写不敏感）、
     * {@code keyword}（模糊命中 用户名 / 商品名）、{@code from}/{@code to}（下单时间范围，含边界）。</p>
     */
    public AdminOrderPageVO adminListOrders(String status, String keyword,
                                            OffsetDateTime from, OffsetDateTime to,
                                            long page, long size) {
        requireTeacherOrAbove();
        long p = Math.max(1, page);
        long s = Math.min(Math.max(1, size), 100);

        LambdaQueryWrapper<ShopOrder> qw = new LambdaQueryWrapper<>();
        if (status != null && !status.isBlank()) {
            qw.eq(ShopOrder::getStatus, status.trim().toUpperCase(Locale.ROOT));
        }
        if (from != null) {
            qw.ge(ShopOrder::getCreatedAt, from);
        }
        if (to != null) {
            qw.le(ShopOrder::getCreatedAt, to);
        }
        if (keyword != null && !keyword.isBlank()) {
            String kw = keyword.trim();
            // 用户名不在 shop_order 表，先按用户名模糊查出匹配的 user id，再并入 OR 条件
            List<Long> matchedUserIds = userMapper.selectList(
                            new LambdaQueryWrapper<User>().select(User::getId)
                                    .apply("lower(username) LIKE lower({0})", "%" + kw + "%"))
                    .stream().map(User::getId).toList();
            qw.and(w -> {
                w.apply("lower(goods_name) LIKE lower({0})", "%" + kw + "%");
                if (!matchedUserIds.isEmpty()) {
                    w.or().in(ShopOrder::getUserId, matchedUserIds);
                }
            });
        }
        qw.orderByDesc(ShopOrder::getId);

        Page<ShopOrder> result = shopOrderMapper.selectPage(new Page<>(p, s), qw);
        Map<Long, String> usernames = resolveUsernames(result.getRecords().stream()
                .map(ShopOrder::getUserId).distinct().toList());

        AdminOrderPageVO vo = new AdminOrderPageVO();
        vo.setTotal(result.getTotal());
        vo.setPage(result.getCurrent());
        vo.setSize(result.getSize());
        for (ShopOrder o : result.getRecords()) {
            vo.getItems().add(toAdminOrderVO(o, usernames.get(o.getUserId())));
        }
        return vo;
    }

    /**
     * 管理端：发放订单（核销，标记已处理）。
     *
     * <p>仅 {@code PENDING} 订单可发放，置为 {@code DONE}；<b>不退币、不扣币</b>
     * （钱在学生兑换时已扣）。状态流转用原子条件 UPDATE 防并发重复处理。</p>
     *
     * <p>权限点 {@link PermKeys#COIN_MANAGE}（教师及以上）。</p>
     */
    @Audit(action = "shop.order.fulfill", targetType = "order", idArg = 0)
    @Transactional
    public AdminOrderVO fulfill(Long orderId) {
        CurrentUser operator = requireTeacherOrAbove();
        ShopOrder order = requireOrder(orderId);
        AuditContext.before(order);

        // 徽章类订单不走「人工发放」通道（阶段60）
        if (GRANT_BADGE_CUSTOM.equals(normalizeGrantType(order.getGrantType()))) {
            throw new IllegalArgumentException("定制徽章订单请使用「通过 / 驳回」审核流程");
        }
        if (GRANT_BADGE_AUTO.equals(normalizeGrantType(order.getGrantType()))) {
            throw new IllegalArgumentException("指定徽章商品兑换即发放，无需人工发放");
        }

        if (ORDER_DONE.equals(order.getStatus())) {
            throw new IllegalArgumentException("该订单已发放，请勿重复操作");
        }
        if (ORDER_CANCELLED.equals(order.getStatus())) {
            throw new IllegalArgumentException("该订单已取消，无法发放");
        }
        if (!ORDER_PENDING.equals(order.getStatus())) {
            throw new IllegalArgumentException("该订单当前状态不可发放");
        }

        int updated = shopOrderMapper.updateStatusIf(orderId, ORDER_PENDING, ORDER_DONE);
        if (updated == 0) {
            // 并发：状态已被他人改动
            throw new IllegalArgumentException("该订单当前状态不可发放（可能已被处理）");
        }
        order.setStatus(ORDER_DONE);
        markFulfillAudit(order, operator);
        return toAdminOrderVO(order, usernameOf(order.getUserId()));
    }

    // ------------------------------------------------------------------
    // 管理：定制徽章审核（阶段60）
    // ------------------------------------------------------------------

    /**
     * 管理端：定制徽章「审核通过」。
     *
     * <p>仅 {@code badge_custom} 且 {@code grant_status=PENDING_REVIEW} 的订单可审核。</p>
     * <p>流程：原子认领（防并发重复）→ 按学生提交的 {@code custom_style} 生成专属徽章
     * （甲方案：{@code badge} 表动态建记录，key={@code custom_<orderId>}）→ 授予该学生 →
     * 订单 {@code DONE} + {@code grant_status=APPROVED}。任一环节异常则整事务回滚。</p>
     *
     * <p>权限点 {@link PermKeys#COIN_MANAGE}。</p>
     */
    @Audit(action = "shop.order.badge.approve", targetType = "order", idArg = 0)
    @Transactional
    public AdminOrderVO approveBadge(Long orderId) {
        CurrentUser operator = requireTeacherOrAbove();
        ShopOrder order = requireOrder(orderId);
        AuditContext.before(order);

        if (!GRANT_BADGE_CUSTOM.equals(normalizeGrantType(order.getGrantType()))) {
            throw new IllegalArgumentException("仅定制徽章订单可审核");
        }
        if (!GRANT_STATUS_PENDING_REVIEW.equals(order.getGrantStatus())) {
            throw new IllegalArgumentException("该订单不在待审核状态");
        }
        if (!ORDER_PENDING.equals(order.getStatus())) {
            throw new IllegalArgumentException("该订单当前状态不可审核");
        }
        CustomBadgeStyle style = parseCustomStyle(order.getCustomStyle());
        if (style == null || trim(style.getName()).isEmpty()) {
            throw new IllegalArgumentException("学生尚未提交定制内容，无法通过");
        }

        // 先原子认领：避免并发下重复生成 / 重复授予
        int updated = shopOrderMapper.approveBadgeIf(orderId, GRANT_STATUS_PENDING_REVIEW,
                ORDER_DONE, GRANT_STATUS_APPROVED, operator.id());
        if (updated == 0) {
            throw new IllegalArgumentException("该订单已被处理");
        }

        // 生成专属徽章（幂等）+ 授予该学生（幂等）
        String badgeKey = "custom_" + orderId;
        badgeService.createCustomBadgeIfAbsent(badgeKey, style.getName(), style.getDescription(),
                style.getIcon(), style.getBgColor(), style.getTextColor(), style.getFontSize(),
                style.getBold(), CUSTOM_BADGE_SORT);
        badgeService.grantToUser(order.getUserId(), badgeKey);

        order.setStatus(ORDER_DONE);
        order.setGrantStatus(GRANT_STATUS_APPROVED);
        order.setReviewedBy(operator.id());
        order.setReviewedAt(OffsetDateTime.now());
        markFulfillAudit(order, operator);
        AuditContext.put("badgeKey", badgeKey);
        return toAdminOrderVO(order, usernameOf(order.getUserId()));
    }

    /**
     * 管理端：定制徽章「驳回」（退币 + 订单取消）。
     *
     * <p>仅 {@code badge_custom} 且 {@code grant_status=PENDING_REVIEW} 的订单可驳回。</p>
     * <p>流程：原子认领 → 退币（原路退回实付，复用 {@link CoinService#credit}）→ 有限库存回补
     * → 订单 {@code CANCELLED} + {@code grant_status=REJECTED} + {@code reject_reason}。</p>
     *
     * <p>权限点 {@link PermKeys#COIN_MANAGE}。</p>
     */
    @Audit(action = "shop.order.badge.reject", targetType = "order", idArg = 0)
    @Transactional
    public AdminOrderVO rejectBadge(Long orderId, String reason) {
        CurrentUser operator = requireTeacherOrAbove();
        ShopOrder order = requireOrder(orderId);
        AuditContext.before(order);

        if (!GRANT_BADGE_CUSTOM.equals(normalizeGrantType(order.getGrantType()))) {
            throw new IllegalArgumentException("仅定制徽章订单可审核");
        }
        if (!GRANT_STATUS_PENDING_REVIEW.equals(order.getGrantStatus())) {
            throw new IllegalArgumentException("该订单不在待审核状态");
        }
        if (!ORDER_PENDING.equals(order.getStatus())) {
            throw new IllegalArgumentException("该订单当前状态不可审核");
        }
        String r = trim(reason);
        if (r.isEmpty()) {
            throw new IllegalArgumentException("请填写驳回理由");
        }
        if (r.length() > 255) {
            throw new IllegalArgumentException("驳回理由不能超过 255 字符");
        }

        // 先原子认领
        int updated = shopOrderMapper.rejectBadgeIf(orderId, GRANT_STATUS_PENDING_REVIEW,
                ORDER_CANCELLED, GRANT_STATUS_REJECTED, r, operator.id());
        if (updated == 0) {
            throw new IllegalArgumentException("该订单已被处理");
        }

        // 退币（原路退回实付）
        int cost = order.getPriceCost() == null ? 0 : order.getPriceCost();
        if (cost > 0) {
            coinService.credit(order.getUserId(), cost,
                    "定制徽章驳回退款：" + order.getGoodsName(), "GOODS", order.getGoodsId());
        }
        // 有限库存回补
        restoreStock(order.getGoodsId(), order.getQuantity());

        order.setStatus(ORDER_CANCELLED);
        order.setGrantStatus(GRANT_STATUS_REJECTED);
        order.setRejectReason(r);
        order.setReviewedBy(operator.id());
        order.setReviewedAt(OffsetDateTime.now());
        markFulfillAudit(order, operator);
        AuditContext.put("rejectReason", r);
        return toAdminOrderVO(order, usernameOf(order.getUserId()));
    }

    // ------------------------------------------------------------------
    // 管理：商品 CRUD
    // ------------------------------------------------------------------

    @Audit(action = "goods.create", targetType = "goods")
    @Transactional
    public GoodsVO create(GoodsCreateRequest req) {
        requireTeacherOrAbove();
        String name = trim(req == null ? null : req.getName());
        if (name.isEmpty()) {
            throw new IllegalArgumentException("商品名称不能为空");
        }
        if (name.length() > MAX_NAME_LENGTH) {
            throw new IllegalArgumentException("商品名称不能超过 " + MAX_NAME_LENGTH + " 字符");
        }
        int price = req.getPrice() == null ? 0 : req.getPrice();
        if (price < 1) {
            throw new IllegalArgumentException("商品价格必须为不小于 1 的整数");
        }

        ShopGoods g = new ShopGoods();
        g.setName(name);
        g.setDescription(req.getDescription());
        g.setPrice(price);
        g.setStock(normalizeStock(req.getStock()));
        g.setPicUrl(req.getPicUrl());
        g.setIsPublished(req.getIsPublished() == null || req.getIsPublished());
        applyGrantConfig(g, req.getGrantType(), req.getBadgeKey(), true);
        shopGoodsMapper.insert(g);
        return toGoodsVO(g);
    }

    @Audit(action = "goods.update", targetType = "goods", idArg = 0)
    @Transactional
    public GoodsVO update(Long id, GoodsUpdateRequest req) {
        requireTeacherOrAbove();
        ShopGoods g = shopGoodsMapper.selectById(id);
        if (g == null) {
            throw new ResourceNotFoundException("商品不存在: id=" + id);
        }
        AuditContext.before(g);
        if (req.getName() != null) {
            String name = trim(req.getName());
            if (name.isEmpty()) {
                throw new IllegalArgumentException("商品名称不能为空");
            }
            if (name.length() > MAX_NAME_LENGTH) {
                throw new IllegalArgumentException("商品名称不能超过 " + MAX_NAME_LENGTH + " 字符");
            }
            g.setName(name);
        }
        if (req.getDescription() != null) {
            g.setDescription(req.getDescription());
        }
        if (req.getPrice() != null) {
            if (req.getPrice() < 1) {
                throw new IllegalArgumentException("商品价格必须为不小于 1 的整数");
            }
            g.setPrice(req.getPrice());
        }
        if (req.getStock() != null) {
            g.setStock(normalizeStock(req.getStock()));
        }
        if (req.getPicUrl() != null) {
            g.setPicUrl(req.getPicUrl());
        }
        if (req.getIsPublished() != null) {
            g.setIsPublished(req.getIsPublished());
        }
        if (req.getGrantType() != null || req.getBadgeKey() != null) {
            applyGrantConfig(g, req.getGrantType(), req.getBadgeKey(), false);
        }
        g.setUpdatedAt(OffsetDateTime.now());
        shopGoodsMapper.updateById(g);
        return toGoodsVO(g);
    }

    @Audit(action = "goods.delete", targetType = "goods", idArg = 0)
    @Transactional
    public void delete(Long id) {
        requireTeacherOrAbove();
        ShopGoods g = shopGoodsMapper.selectById(id);
        if (g == null) {
            throw new ResourceNotFoundException("商品不存在: id=" + id);
        }
        AuditContext.before(g);
        shopGoodsMapper.deleteById(id);
    }

    // ------------------------------------------------------------------
    // 内部
    // ------------------------------------------------------------------

    private CurrentUser requireTeacherOrAbove() {
        return PermissionService.require(PermKeys.COIN_MANAGE, "仅教师或管理员可管理商城商品");
    }

    /**
     * 归一化发放类型：空 → {@code none}；未知值 → {@code none}（安全回退，保持旧行为）。
     */
    private static String normalizeGrantType(String grantType) {
        if (grantType == null || grantType.isBlank()) {
            return GRANT_NONE;
        }
        String v = grantType.trim().toLowerCase(Locale.ROOT);
        return GRANT_TYPES.contains(v) ? v : GRANT_NONE;
    }

    /**
     * 应用商品的「发放类型」配置（创建 / 更新）。
     *
     * <p>{@code badge_auto} 时必须提供有效 {@code badge_key}（指向存在的徽章）；其余类型清空 {@code badge_key}。</p>
     *
     * @param isCreate true=创建（grantType 为空按 none）；false=更新（grantType 为空沿用原值）
     */
    private void applyGrantConfig(ShopGoods g, String grantType, String badgeKey, boolean isCreate) {
        String gt;
        if (grantType == null) {
            gt = isCreate ? GRANT_NONE : normalizeGrantType(g.getGrantType());
        } else {
            gt = normalizeGrantType(grantType);
        }
        String bk = null;
        if (GRANT_BADGE_AUTO.equals(gt)) {
            String candidate = badgeKey != null ? badgeKey.trim() : (isCreate ? null : g.getBadgeKey());
            if (candidate == null || candidate.isBlank()) {
                throw new IllegalArgumentException("「指定徽章」商品必须选择一个徽章");
            }
            if (!badgeService.badgeExists(candidate)) {
                throw new IllegalArgumentException("徽章不存在: " + candidate);
            }
            bk = candidate;
        }
        g.setGrantType(gt);
        g.setBadgeKey(bk);
    }

    /** 校验并归一化学生提交的定制内容。 */
    private CustomBadgeStyle normalizeCustomStyle(CustomBadgeStyle raw) {
        if (raw == null) {
            throw new IllegalArgumentException("定制内容不能为空");
        }
        String name = trim(raw.getName());
        if (name.isEmpty()) {
            throw new IllegalArgumentException("请填写徽章名称");
        }
        if (name.length() > MAX_CUSTOM_NAME_LENGTH) {
            throw new IllegalArgumentException("徽章名称不能超过 " + MAX_CUSTOM_NAME_LENGTH + " 字符");
        }
        String icon = trim(raw.getIcon());
        if (icon.length() > 50) {
            throw new IllegalArgumentException("图标名不能超过 50 字符");
        }
        Integer fontSize = raw.getFontSize();
        if (fontSize != null && (fontSize < 8 || fontSize > 72)) {
            throw new IllegalArgumentException("字号需在 8~72 之间");
        }
        String bgColor = normalizeColor(raw.getBgColor(), "背景色");
        String textColor = normalizeColor(raw.getTextColor(), "文字颜色");
        String description = trim(raw.getDescription());
        if (description.length() > MAX_CUSTOM_DESC_LENGTH) {
            throw new IllegalArgumentException("描述不能超过 " + MAX_CUSTOM_DESC_LENGTH + " 字符");
        }

        CustomBadgeStyle out = new CustomBadgeStyle();
        out.setName(name);
        out.setIcon(icon.isEmpty() ? null : icon);
        out.setFontSize(fontSize);
        out.setBold(raw.getBold());
        out.setBgColor(bgColor);
        out.setTextColor(textColor);
        out.setDescription(description.isEmpty() ? null : description);
        return out;
    }

    /** 颜色归一化：空 → null；否则需为 #RGB / #RRGGBB。 */
    private static String normalizeColor(String raw, String label) {
        String v = trim(raw);
        if (v.isEmpty()) {
            return null;
        }
        if (!COLOR_PATTERN.matcher(v).matches()) {
            throw new IllegalArgumentException(label + "格式非法（应为 #RGB 或 #RRGGBB）: " + raw);
        }
        return v;
    }

    private String serializeCustomStyle(CustomBadgeStyle style) {
        try {
            return objectMapper.writeValueAsString(style);
        } catch (Exception e) {
            throw new IllegalArgumentException("定制内容序列化失败");
        }
    }

    /** 解析订单的 {@code custom_style} JSON 文本（失败 / 为空返回 null）。 */
    private CustomBadgeStyle parseCustomStyle(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readValue(json, CustomBadgeStyle.class);
        } catch (Exception e) {
            log.warn("解析定制徽章内容失败: {}", e.getMessage());
            return null;
        }
    }

    /** 回补有限库存（无限库存 -1 不动，避免破坏 -1 语义）。 */
    private void restoreStock(Long goodsId, Integer quantity) {
        if (goodsId == null) {
            return;
        }
        ShopGoods g = shopGoodsMapper.selectById(goodsId);
        if (g == null) {
            return;
        }
        long stock = g.getStock() == null ? -1L : g.getStock();
        if (stock < 0) {
            return;
        }
        int qty = quantity == null ? 1 : quantity;
        shopGoodsMapper.incrementStock(goodsId, qty);
    }

    private GoodsVO toGoodsVO(ShopGoods g) {
        GoodsVO vo = new GoodsVO();
        vo.setId(g.getId());
        vo.setName(g.getName());
        vo.setDescription(g.getDescription());
        vo.setPrice(g.getPrice());
        vo.setStock(g.getStock());
        vo.setPicUrl(g.getPicUrl());
        vo.setIsPublished(g.getIsPublished());
        vo.setGrantType(normalizeGrantType(g.getGrantType()));
        vo.setBadgeKey(g.getBadgeKey());
        vo.setCreatedAt(g.getCreatedAt());
        vo.setUpdatedAt(g.getUpdatedAt());
        return vo;
    }

    private OrderVO toOrderVO(ShopOrder o) {
        OrderVO vo = new OrderVO();
        vo.setId(o.getId());
        vo.setGoodsId(o.getGoodsId());
        vo.setGoodsName(o.getGoodsName());
        vo.setPriceCost(o.getPriceCost());
        vo.setQuantity(o.getQuantity());
        vo.setStatus(o.getStatus());
        vo.setGrantType(normalizeGrantType(o.getGrantType()));
        vo.setGrantStatus(o.getGrantStatus());
        vo.setCustomStyle(parseCustomStyle(o.getCustomStyle()));
        vo.setRejectReason(o.getRejectReason());
        vo.setCreatedAt(o.getCreatedAt());
        return vo;
    }

    private AdminOrderVO toAdminOrderVO(ShopOrder o, String username) {
        AdminOrderVO vo = new AdminOrderVO();
        vo.setId(o.getId());
        vo.setUserId(o.getUserId());
        vo.setUsername(username);
        vo.setGoodsId(o.getGoodsId());
        vo.setGoodsName(o.getGoodsName());
        vo.setQuantity(o.getQuantity());
        vo.setPriceCost(o.getPriceCost());
        vo.setStatus(o.getStatus());
        vo.setGrantType(normalizeGrantType(o.getGrantType()));
        vo.setGrantStatus(o.getGrantStatus());
        vo.setCustomStyle(parseCustomStyle(o.getCustomStyle()));
        vo.setRejectReason(o.getRejectReason());
        vo.setReviewedBy(o.getReviewedBy());
        vo.setReviewedAt(o.getReviewedAt());
        vo.setCreatedAt(o.getCreatedAt());
        return vo;
    }

    /** 取订单（不存在抛 404；orderId 为空抛 400）。 */
    private ShopOrder requireOrder(Long orderId) {
        if (orderId == null) {
            throw new IllegalArgumentException("请选择要操作的订单");
        }
        ShopOrder order = shopOrderMapper.selectById(orderId);
        if (order == null) {
            throw new ResourceNotFoundException("订单不存在: id=" + orderId);
        }
        return order;
    }

    /** 记录发放 / 撤销发放 / 审核的审计明细（表无发放人列，故只在审计里体现）。 */
    private void markFulfillAudit(ShopOrder order, CurrentUser operator) {
        AuditContext.targetId(order.getId());
        AuditContext.targetName(order.getGoodsName());
        AuditContext.put("orderId", order.getId());
        AuditContext.put("userId", order.getUserId());
        AuditContext.put("operatorId", operator == null ? null : operator.id());
        AuditContext.put("status", order.getStatus());
        AuditContext.put("grantStatus", order.getGrantStatus());
    }

    private String usernameOf(Long userId) {
        if (userId == null) {
            return null;
        }
        User u = userMapper.selectById(userId);
        return u == null ? null : u.getUsername();
    }

    private Map<Long, String> resolveUsernames(List<Long> userIds) {
        if (userIds == null || userIds.isEmpty()) {
            return Map.of();
        }
        Map<Long, String> out = new HashMap<>();
        for (User u : userMapper.selectBatchIds(userIds)) {
            out.put(u.getId(), u.getUsername());
        }
        return out;
    }

    // ------------------------------------------------------------------
    // 商品兑换券（福利券）
    // ------------------------------------------------------------------

    /** 学生端：我手上可用（未用且未过期）的券。 */
    public java.util.List<com.ojtime.web.coin.dto.MyCouponVO> myCoupons(Long userId) {
        LambdaQueryWrapper<GoodsCoupon> qw = new LambdaQueryWrapper<>();
        qw.eq(GoodsCoupon::getUserId, userId)
                .eq(GoodsCoupon::getUsed, false)
                .and(w -> w.isNull(GoodsCoupon::getExpiresAt)
                        .or().gt(GoodsCoupon::getExpiresAt, java.time.OffsetDateTime.now()))
                .orderByAsc(GoodsCoupon::getId);
        var allowed = classCatalog.allowedGoods(userId);
        if (allowed.isPresent()) {
            if (allowed.get().isEmpty()) return List.of();
            qw.in(GoodsCoupon::getGoodsId, allowed.get());
        }
        java.util.List<GoodsCoupon> list = goodsCouponMapper.selectList(qw);
        java.util.List<com.ojtime.web.coin.dto.MyCouponVO> out = new java.util.ArrayList<>();
        for (GoodsCoupon c : list) {
            com.ojtime.web.coin.dto.MyCouponVO vo = new com.ojtime.web.coin.dto.MyCouponVO();
            vo.setId(c.getId());
            vo.setGoodsId(c.getGoodsId());
            ShopGoods g = shopGoodsMapper.selectById(c.getGoodsId());
            vo.setGoodsName(g == null ? "（商品已删除）" : g.getName());
            vo.setSource(c.getSource());
            vo.setNote(c.getNote());
            vo.setExpiresAt(c.getExpiresAt());
            vo.setExpired(false);
            out.add(vo);
        }
        return out;
    }

    /**
     * 管理端：批量发券。
     *
     * <p>给一批学生发放指定商品的兑换券。重复调用不去重（同一人发两张就是两张），
     * 因为活动场景可能需要多发。</p>
     *
     * @return 实际发放张数
     */
    @Audit(action = "shop.coupon.grant", targetType = "goods", idArg = 0)
    @Transactional
    public int grantCoupons(com.ojtime.web.coin.dto.GrantCouponRequest req) {
        if (req == null || req.getGoodsId() == null) {
            throw new IllegalArgumentException("请选择商品");
        }
        if (req.getUserIds() == null || req.getUserIds().isEmpty()) {
            throw new IllegalArgumentException("请选择学生");
        }
        String src = trim(req.getSource());
        if (src.isEmpty()) {
            throw new IllegalArgumentException("请填写来源说明（方便以后追溯）");
        }
        if (src.length() > 100) {
            throw new IllegalArgumentException("来源说明不能超过 100 字符");
        }
        if (req.getNote() != null && req.getNote().length() > 255) {
            throw new IllegalArgumentException("备注不能超过 255 字符");
        }
        ShopGoods goods = shopGoodsMapper.selectById(req.getGoodsId());
        if (goods == null) {
            throw new ResourceNotFoundException("商品不存在: id=" + req.getGoodsId());
        }

        com.ojtime.web.auth.CurrentUser operator = requireTeacherOrAbove();
        int n = 0;
        for (Long uid : req.getUserIds()) {
            if (uid == null) {
                continue;
            }
            GoodsCoupon c = new GoodsCoupon();
            c.setUserId(uid);
            c.setGoodsId(req.getGoodsId());
            c.setSource(src);
            c.setNote(req.getNote());
            c.setUsed(false);
            c.setExpiresAt(req.getExpiresAt());
            c.setCreatedBy(operator.id());
            goodsCouponMapper.insert(c);
            n++;
        }
        return n;
    }

    /** 库存归一化：null → -1（无限）；负数（非 -1）非法。 */
    private static Long normalizeStock(Long stock) {
        if (stock == null) {
            return -1L;
        }
        if (stock < -1) {
            throw new IllegalArgumentException("库存不能小于 -1");
        }
        return stock;
    }

    private static String trim(String s) {
        return s == null ? "" : s.trim();
    }
}
