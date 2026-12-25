package com.ojtime.web.coin;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.ojtime.web.auth.perm.RealnameMasker;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.coin.dto.CoinOverviewVO;
import com.ojtime.web.record.entity.User;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.ojtime.web.audit.Audit;
import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.coin.dto.BatchAdjustRecordVO;
import com.ojtime.web.coin.dto.BatchAdjustResultVO;
import com.ojtime.web.coin.dto.CoinTransactionPageVO;
import com.ojtime.web.coin.dto.CoinTransactionVO;
import com.ojtime.web.coin.dto.GiftResultVO;
import com.ojtime.web.coin.entity.CoinFirstAc;
import com.ojtime.web.coin.entity.CoinPendingAward;import com.ojtime.web.coin.entity.CoinTransaction;
import com.ojtime.web.coin.mapper.CoinFirstAcMapper;
import com.ojtime.web.coin.mapper.CoinPendingAwardMapper;
import java.time.OffsetDateTime;
import java.util.List;
import com.ojtime.web.coin.mapper.CoinTransactionMapper;
import com.ojtime.web.common.ResourceNotFoundException;
import com.ojtime.web.problem.entity.Problem;
import com.ojtime.web.problem.mapper.ProblemMapper;
import com.ojtime.web.record.entity.User;
import com.ojtime.web.record.mapper.UserMapper;
import com.ojtime.web.setting.SystemSettingService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 哇点服务：余额查询、流水、首次 AC 发币（读系统设置）、入账/扣减、管理员调整、批量发币、互赠。
 *
 * <p>余额变更统一走 {@link UserMapper#changeBalance} 原子 SQL，扣减时带
 * {@code coin_balance + amount >= 0} 条件，天然防超兑；coin_total 只在
 * 入账（amount &gt; 0）时累加，扣减不影响累计。</p>
 */
@Service
public class CoinService {

    private static final Logger log = LoggerFactory.getLogger(CoinService.class);

    private final UserMapper userMapper;
    private final CoinTransactionMapper coinTransactionMapper;
    private final CoinFirstAcMapper coinFirstAcMapper;
    private final ProblemMapper problemMapper;
    private final SystemSettingService systemSettingService;
    private final RealnameMasker realnameMasker;
    /** 比赛内首 AC 待发放哇点（赛后结算） */
    private final CoinPendingAwardMapper coinPendingAwardMapper;

    private final com.ojtime.web.clazz.CampusScope campusScope;

    public CoinService(UserMapper userMapper,
                       CoinTransactionMapper coinTransactionMapper,
                       CoinFirstAcMapper coinFirstAcMapper,
                       ProblemMapper problemMapper,
                       SystemSettingService systemSettingService,
                       RealnameMasker realnameMasker,
                       CoinPendingAwardMapper coinPendingAwardMapper,
                       com.ojtime.web.clazz.CampusScope campusScope) {
        this.userMapper = userMapper;
        this.coinTransactionMapper = coinTransactionMapper;
        this.coinFirstAcMapper = coinFirstAcMapper;
        this.problemMapper = problemMapper;
        this.systemSettingService = systemSettingService;
        this.realnameMasker = realnameMasker;
        this.coinPendingAwardMapper = coinPendingAwardMapper;
        this.campusScope = campusScope;
    }

    /**
     * 全员哇点总览（需 coin.overview）：分页列出所有用户的当前余额 + 累计获得。
     * keyword 可按用户名 / 实名模糊。
     */
    public CoinOverviewVO overview(long page, long size, String keyword) {
        PermissionService.require(PermKeys.COIN_OVERVIEW, "无权限查看哇点总览");
        long p = Math.max(1, page);
        long s = Math.min(Math.max(1, size), 200);
        LambdaQueryWrapper<User> qw = new LambdaQueryWrapper<>();
        if (keyword != null && !keyword.isBlank()) {
            String kw = keyword.trim();
            qw.and(w -> w.apply("lower(username) LIKE lower({0})", "%" + kw + "%")
                    .or().apply("lower(realname) LIKE lower({0})", "%" + kw + "%"));
        }
        qw.orderByDesc(User::getCoinBalance);
        Page<User> result = userMapper.selectPage(new Page<>(p, s), qw);
        CoinOverviewVO vo = new CoinOverviewVO();
        vo.setTotal(result.getTotal());
        vo.setPage(result.getCurrent());
        vo.setSize(result.getSize());
        org.springframework.security.core.context.SecurityContextHolder.getContext();
        com.ojtime.web.auth.CurrentUser viewer = com.ojtime.web.auth.AuthUtils.currentUser();
        for (User u : result.getRecords()) {
            CoinOverviewVO.Row row = new CoinOverviewVO.Row();
            row.setId(u.getId());
            row.setUsername(u.getUsername());
            row.setRealname(realnameMasker.mask(u.getRealname(), u.getId(), viewer));
            row.setBalance(u.getCoinBalance() == null ? 0L : u.getCoinBalance());
            row.setTotal(u.getCoinTotal() == null ? 0L : u.getCoinTotal());
            vo.getItems().add(row);
        }
        // 合计（全站余额之和）
        Long sum = userMapper.selectList(new LambdaQueryWrapper<User>().select(User::getCoinBalance))
                .stream().map(x -> x.getCoinBalance() == null ? 0L : x.getCoinBalance())
                .reduce(0L, Long::sum);
        vo.setBalanceSum(sum);
        return vo;
    }

    // ------------------------------------------------------------------
    // 查询
    // ------------------------------------------------------------------

    public long getBalance(Long userId) {
        User user = requireUser(userId);
        return user.getCoinBalance() == null ? 0L : user.getCoinBalance();
    }

    public long getTotal(Long userId) {
        User user = requireUser(userId);
        return user.getCoinTotal() == null ? 0L : user.getCoinTotal();
    }

    /** 分页查询某用户的流水（id 降序）。 */
    public CoinTransactionPageVO listTransactions(Long userId, long page, long size) {
        long p = Math.max(1, page);
        long s = Math.min(Math.max(1, size), 100);

        LambdaQueryWrapper<CoinTransaction> qw = new LambdaQueryWrapper<>();
        qw.eq(CoinTransaction::getUserId, userId).orderByDesc(CoinTransaction::getId);
        Page<CoinTransaction> result = coinTransactionMapper.selectPage(new Page<>(p, s), qw);

        CoinTransactionPageVO vo = new CoinTransactionPageVO();
        vo.setTotal(result.getTotal());
        vo.setPage(result.getCurrent());
        vo.setSize(result.getSize());
        for (CoinTransaction t : result.getRecords()) {
            CoinTransactionVO item = new CoinTransactionVO();
            item.setId(t.getId());
            item.setAmount(t.getAmount());
            item.setBalanceAfter(t.getBalanceAfter());
            item.setReason(t.getReason());
            item.setRelatedType(t.getRelatedType());
            item.setRelatedId(t.getRelatedId());
            item.setCreatedAt(t.getCreatedAt());
            vo.getItems().add(item);
        }
        return vo;
    }

    // ------------------------------------------------------------------
    // 发币 / 扣减 / 调整
    // ------------------------------------------------------------------

    /**
     * 首次 AC 发币（对齐 HydroOJ 真实规则）：
     * 读系统设置（coin.enabled / coin.contest_enabled / coin.amount），
     * 先写 {@code coin_first_ac} 去重（唯一冲突=已发过，直接返回），
     * 成功则按系统设置金额发币并写流水。任何异常都不应影响判题主流程（调用方 try/catch）。
     *
     * @param inContest 是否比赛内提交（比赛内 AC 是否发币由 coin.contest_enabled 决定）
     */
    @Transactional
    public void awardFirstAc(Long userId, Long problemId, boolean inContest) {
        awardFirstAc(userId, problemId, inContest, null, null);
    }

    /**
     * 首次 AC 奖励。
     *
     * @param contestId 比赛 id（非比赛提交为 null）
     * @param recordId  触发首 AC 的提交 id（便于排查）
     *
     * <p><b>OI 赛中盲测</b>：比赛内的首 AC <b>不实时入账</b>，
     * 而是登记一条待发放记录，等该场比赛结束后由
     * {@link #settlePendingByContest(Long)} 统一发放。
     * 否则选手可通过哇点余额变化推断自己是否 AC。</p>
     */
    public void awardFirstAc(Long userId, Long problemId, boolean inContest, Long contestId, Long recordId) {
        if (userId == null || problemId == null) {
            return;
        }
        // 关闭发币 → 不发
        if (!systemSettingService.isCoinEnabled()) {
            return;
        }
        // 比赛内提交且关闭比赛发币 → 不发
        if (inContest && !systemSettingService.isCoinContestEnabled()) {
            return;
        }
        int amount = systemSettingService.getCoinAmount();
        if (amount <= 0) {
            return;
        }

        CoinFirstAc first = new CoinFirstAc();
        first.setUserId(userId);
        first.setProblemId(problemId);
        try {
            coinFirstAcMapper.insert(first);
        } catch (DuplicateKeyException e) {
            // 已发过首次通过奖励，重判/重跑不重复发
            log.debug("首次 AC 奖励已发过，跳过 userId={} problemId={}", userId, problemId);
            return;
        }

        String pid = "";
        Problem problem = problemMapper.selectById(problemId);
        if (problem != null && problem.getPid() != null) {
            pid = problem.getPid();
        }

        // ---- OI 赛中：只登记待发放，不实时入账（盲测） ----
        if (inContest && contestId != null) {
            try {
                CoinPendingAward pending = new CoinPendingAward();
                pending.setUserId(userId);
                pending.setProblemId(problemId);
                pending.setContestId(contestId);
                pending.setRecordId(recordId);
                pending.setAmount(amount);
                pending.setReason("答题：比赛题目 " + pid);
                pending.setStatus(CoinPendingAward.STATUS_PENDING);
                pending.setCreatedAt(OffsetDateTime.now());
                coinPendingAwardMapper.insert(pending);
                log.info("比赛内首 AC 登记待发放（赛后结算） userId={} problemId={} contestId={} amount={}",
                        userId, problemId, contestId, amount);
            } catch (DuplicateKeyException e) {
                log.debug("待发放已登记，跳过 userId={} problemId={} contestId={}", userId, problemId, contestId);
            }
            return;
        }

        // ---- 非比赛：实时入账 ----
        String reason = "答题：" + pid;
        credit(userId, amount, reason, "PROBLEM", problemId);
        log.info("首次 AC 发币成功 userId={} problemId={} amount={} inContest={}",
                userId, problemId, amount, inContest);
    }

    /**
     * 结算某场比赛的全部待发放哇点（幂等）。
     *
     * <p>比赛结束后调用：把该场所有 PENDING 记录逐条入账并标记为 SETTLED。
     * 单条失败不影响其它记录（仍保留 PENDING，下次重试）。</p>
     *
     * @return 实际结算条数
     */
    @Transactional
    public int settlePendingByContest(Long contestId) {
        if (contestId == null) {
            return 0;
        }
        List<CoinPendingAward> list = coinPendingAwardMapper.selectList(
                new LambdaQueryWrapper<CoinPendingAward>()
                        .eq(CoinPendingAward::getContestId, contestId)
                        .eq(CoinPendingAward::getStatus, CoinPendingAward.STATUS_PENDING));
        int done = 0;
        for (CoinPendingAward p : list) {
            try {
                credit(p.getUserId(), p.getAmount(), p.getReason(), "PROBLEM", p.getProblemId());
                p.setStatus(CoinPendingAward.STATUS_SETTLED);
                p.setSettledAt(OffsetDateTime.now());
                coinPendingAwardMapper.updateById(p);
                done++;
            } catch (Exception e) {
                log.warn("待发放哇点结算失败 id={} userId={} err={}",
                        p.getId(), p.getUserId(), e.getMessage());
            }
        }
        log.info("比赛待发放哇点结算完成 contestId={} 总数={} 成功={}", contestId, list.size(), done);
        return done;
    }

    /**
     * 结算所有「已结束比赛的待发放哇点」（定时任务入口）。
     *
     * @return 本次结算的总条数
     */
    @Transactional
    public int settleAllEndedContests() {
        // 用 SQL 直接筛出「存在待发放且比赛已结束」的 contestId，避免逐条查库
        List<CoinPendingAward> pendings = coinPendingAwardMapper.selectList(
                new LambdaQueryWrapper<CoinPendingAward>()
                        .eq(CoinPendingAward::getStatus, CoinPendingAward.STATUS_PENDING)
                        .inSql(CoinPendingAward::getContestId,
                                "SELECT id FROM contest WHERE deleted = false "
                                        + "AND end_at IS NOT NULL AND end_at <= now()"));
        java.util.Set<Long> contestIds = new java.util.LinkedHashSet<>();
        for (CoinPendingAward p : pendings) {
            if (p.getContestId() != null) {
                contestIds.add(p.getContestId());
            }
        }
        int total = 0;
        for (Long cid : contestIds) {
            total += settlePendingByContest(cid);
        }
        if (total > 0) {
            log.info("定时结算待发放哇点完成，共 {} 条，涉及 {} 场比赛", total, contestIds.size());
        }
        return total;
    }

    /**
     * 入账（正数加币）。供首次 AC 等场景调用。
     */
    @Transactional
    public long credit(Long userId, int amount, String reason, String relatedType, Long relatedId) {
        if (amount <= 0) {
            throw new IllegalArgumentException("发放金额必须为正数");
        }
        return applyBalanceChange(userId, amount, reason, relatedType, relatedId, null);
    }

    /**
     * 扣减（正数参数，内部转负数）。供商城兑换调用；余额不足抛异常。
     */
    @Transactional
    public long debit(Long userId, int amount, String reason, String relatedType, Long relatedId) {
        if (amount <= 0) {
            throw new IllegalArgumentException("扣减金额必须为正数");
        }
        return applyBalanceChange(userId, -amount, reason, relatedType, relatedId, null);
    }

    /**
     * 管理员手动调整哇点（正=加，负=扣，不能为 0）。仅超级管理员（permission &gt;= 100）。
     */
    @Audit(action = "coin.adjust", targetType = "user", idArg = 0)
    @Transactional
    public long adjust(Long userId, int amount, String reason, Long operatorId) {
        return adjust(userId, amount, reason, operatorId, null);
    }

    /**
     * 管理员手动调整哇点（带「是否计入累计获得」开关）。
     *
     * @param countTotal 是否计入「累计获得」；null / true = 计入（正常发币），
     *        false = 不计入（补发、补偿、退款等——余额照加，但不算作新获得的哇点）
     */
    @Audit(action = "coin.adjust", targetType = "user", idArg = 0)
    @Transactional
    public long adjust(Long userId, int amount, String reason, Long operatorId, Boolean countTotal) {
        requireAdmin();
        // 多校区改造 R6c：校区级只能调整本校区学生（校级 coin.adjust.school 可跨校区）
        User target = userMapper.selectById(userId);
        if (target != null && !campusScope.withinCampus(com.ojtime.web.auth.AuthUtils.requireUser(),
                target.getCampusId(), PermKeys.COIN_ADJUST_SCHOOL)) {
            throw new org.springframework.security.access.AccessDeniedException("无权调整其他校区学生的哇点");
        }
        return applyAdjust(userId, amount, reason, operatorId, countTotal);
    }

    /**
     * 批量发币（教师/管理员）。文本每行 `用户名,数量,说明`（逗号或 tab），
     * 数量 0 跳过；用户不存在/金额非法等错误逐行收集，不中断整批。
     *
     * @param draft true 时仅预览解析结果，不落库
     */
    @Audit(action = "coin.batch", targetType = "user")
    @Transactional
    public BatchAdjustResultVO batchAdjust(String coinsText, boolean draft, Long operatorId) {
        return batchAdjust(coinsText, draft, operatorId, null);
    }

    /**
     * 批量发币（带「是否计入累计获得」开关）。
     *
     * @param countTotal 是否计入「累计获得」；null / true = 计入，
     *        false = 不计入（补发、补偿、退款类）
     */
    @Audit(action = "coin.batch", targetType = "user")
    @Transactional
    public BatchAdjustResultVO batchAdjust(String coinsText, boolean draft, Long operatorId, Boolean countTotal) {
        requireTeacherOrAbove();
        BatchAdjustResultVO result = new BatchAdjustResultVO();
        if (coinsText == null || coinsText.isBlank()) {
            throw new IllegalArgumentException("批量发币文本不能为空");
        }
        for (String rawLine : coinsText.split("\\R")) {
            String line = rawLine.trim();
            if (line.isEmpty()) {
                continue;
            }
            String[] parts = line.split("\\t", 3);
            if (parts.length < 2) {
                parts = line.split("[,，]", 3);
            }
            if (parts.length < 2) {
                result.getMessages().add("格式错误（应为 用户名,数量,说明）: " + line);
                continue;
            }
            String username = parts[0].trim();
            String amountStr = parts[1].trim();
            String reason = parts.length >= 3 ? parts[2].trim() : "";
            if (username.isEmpty()) {
                result.getMessages().add("用户名为空: " + line);
                continue;
            }
            int amount;
            try {
                amount = Integer.parseInt(amountStr);
            } catch (NumberFormatException e) {
                result.getMessages().add("数量非法: " + line);
                continue;
            }
            if (amount == 0) {
                continue; // 数量 0 跳过
            }
            User user = findByUsername(username);
            if (user == null) {
                result.getMessages().add("用户不存在: " + username);
                continue;
            }
            // 多校区改造 R6c：校区级只能给本校区学生发币
            if (!campusScope.withinCampus(com.ojtime.web.auth.AuthUtils.currentUser(),
                    user.getCampusId(), PermKeys.COIN_BATCH_SCHOOL)) {
                result.getMessages().add("非本校区用户，已跳过: " + username);
                continue;
            }
            String appliedReason = reason.isEmpty() ? "批量发币" : reason;
            if (!draft) {
                try {
                    applyAdjust(user.getId(), amount, appliedReason, operatorId, countTotal);
                } catch (RuntimeException e) {
                    result.getMessages().add("调整失败（" + username + "）: " + e.getMessage());
                    continue;
                }
            }
            result.getRecords().add(BatchAdjustRecordVO.of(username, user.getId(), amount, appliedReason));
        }
        return result;
    }

    /**
     * 用户互赠哇点（登录）。受系统开关 {@code coin.gift_enabled}（默认关闭）控制。
     */
    @Audit(action = "coin.gift", targetType = "user", idArg = 1)
    @Transactional
    public GiftResultVO gift(Long fromUserId, String toUsername, int amount, String message) {
        if (!systemSettingService.isGiftEnabled()) {
            throw new IllegalArgumentException("赠送功能已被管理员关闭");
        }
        if (toUsername == null || toUsername.isBlank()) {
            throw new IllegalArgumentException("请填写接收人用户名");
        }
        if (amount <= 0) {
            throw new IllegalArgumentException("赠送金额必须为正数");
        }
        User from = requireUser(fromUserId);
        if (toUsername.equalsIgnoreCase(from.getUsername()) || "guest".equalsIgnoreCase(toUsername)) {
            throw new IllegalArgumentException("不能赠送给自己或 Guest");
        }
        User to = findByUsername(toUsername);
        if (to == null) {
            throw new ResourceNotFoundException("接收用户不存在: " + toUsername);
        }

        String note = (message == null || message.isBlank()) ? "" : "（" + message.trim() + "）";
        long fromBalance = applyBalanceChange(from.getId(), -amount,
                "赠送哇点给 " + to.getUsername() + note, "GIFT", to.getId(), from.getId());
        long toBalance = applyBalanceChange(to.getId(), amount,
                "收到 " + from.getUsername() + " 的赠送" + note, "GIFT", from.getId(), from.getId());

        GiftResultVO vo = new GiftResultVO();
        vo.setFromBalance(fromBalance);
        vo.setToBalance(toBalance);
        return vo;
    }

    // ------------------------------------------------------------------
    // 内部
    // ------------------------------------------------------------------

    /** 原子变更余额 + 写流水，返回变更后余额。 */
    private long applyBalanceChange(Long userId, int amount, String reason,
                                   String relatedType, Long relatedId, Long operatorId) {
        return applyBalanceChange(userId, amount, reason, relatedType, relatedId, operatorId, null);
    }

    /**
     * 原子变更余额 + 写流水，返回变更后余额。
     *
     * <p>「累计获得」（coin_total）只计入真正的新增收益：
     * 「首次 AC 奖励(PROBLEM)」与「老师/管理员主动发放(ADJUST)」；
     * 取消订单退款(GOODS)、同学间赠送(GIFT) 不计入。</p>
     *
     * @param countTotalOverride 非 null 时强制指定是否计入累计获得。
     *        用于「补发 / 补偿 / 退款」类加币：余额照加，但不算作新获得的哇点。
     */
    private long applyBalanceChange(Long userId, int amount, String reason,
                                   String relatedType, Long relatedId, Long operatorId,
                                   Boolean countTotalOverride) {
        boolean countTotal;
        if (countTotalOverride != null) {
            countTotal = countTotalOverride;
        } else {
            countTotal = "PROBLEM".equals(relatedType) || "ADJUST".equals(relatedType);
        }
        int updated = userMapper.changeBalance(userId, amount, countTotal);
        if (updated == 0) {
            if (amount < 0) {
                throw new IllegalArgumentException("哇点余额不足");
            }
            throw new ResourceNotFoundException("用户不存在: " + userId);
        }
        long balanceAfter = getBalance(userId);

        CoinTransaction t = new CoinTransaction();
        t.setUserId(userId);
        t.setAmount(amount);
        t.setBalanceAfter(balanceAfter);
        t.setReason(reason);
        t.setRelatedType(relatedType);
        t.setRelatedId(relatedId);
        t.setOperatorId(operatorId);
        coinTransactionMapper.insert(t);
        return balanceAfter;
    }

    /** 调整（无权限校验，供 adjust / batchAdjust 复用）。 */
    private long applyAdjust(Long userId, int amount, String reason, Long operatorId) {
        return applyAdjust(userId, amount, reason, operatorId, null);
    }

    /**
     * 调整（无权限校验，供 adjust / batchAdjust 复用）。
     *
     * @param countTotal 是否计入「累计获得」；null = 默认计入（ADJUST 类）。
     *        补发 / 补偿 / 退款类加币传 false：余额照加，但不抬高累计获得。
     */
    private long applyAdjust(Long userId, int amount, String reason, Long operatorId, Boolean countTotal) {
        requireUser(userId);
        if (amount == 0) {
            throw new IllegalArgumentException("调整金额不能为 0");
        }
        String r = (reason == null || reason.isBlank()) ? "管理员调整" : reason.trim();
        return applyBalanceChange(userId, amount, r, "ADJUST", null, operatorId, countTotal);
    }

    private User requireUser(Long userId) {
        User user = userMapper.selectById(userId);
        if (user == null) {
            throw new ResourceNotFoundException("用户不存在: " + userId);
        }
        return user;
    }

    private User findByUsername(String username) {
        return userMapper.selectOne(new LambdaQueryWrapper<User>()
                .eq(User::getUsername, username));
    }

    private void requireAdmin() {
        PermissionService.require(PermKeys.COIN_ADJUST, "仅管理员可手动调整哇点");
    }

    private void requireTeacherOrAbove() {
        PermissionService.require(PermKeys.COIN_BATCH, "仅教师或管理员可批量发币");
    }
}
