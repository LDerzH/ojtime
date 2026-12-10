package com.ojtime.web.ladder;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.ojtime.web.contest.RankingService;
import com.ojtime.web.contest.dto.RankingCellVO;
import com.ojtime.web.contest.dto.RankingRowVO;
import com.ojtime.web.contest.dto.RankingVO;
import com.ojtime.web.contest.entity.Contest;
import com.ojtime.web.contest.mapper.ContestMapper;
import com.ojtime.web.ladder.entity.RatingChange;
import com.ojtime.web.ladder.entity.UserRating;
import com.ojtime.web.ladder.mapper.LadderSettledContestMapper;
import com.ojtime.web.ladder.mapper.RatingChangeMapper;
import com.ojtime.web.ladder.mapper.UserRatingMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 天梯结算器：按比赛最终名次做 Elo 积分调整。
 *
 * <p><b>算法（Codeforces 式 Elo，只看名次）</b>：一场比赛的有效提交者按榜单名次排 1..N。
 * 对第 i 名：实际得分 {@code actual = (N-i)/(N-1)}（第一名 1，最后一名 0；N=1 时取 0.5）；
 * 期望得分 {@code expected = 1/(N-1) · Σ_{j≠i} 1/(1+10^((R_j-R_i)/400))}（对手平均胜率）；
 * 变化 {@code delta = round(K · (actual − expected))}；新分 = 旧分 + delta，钳制到 [minRating, maxRating]。
 * K、初始分、段位、门槛等全部来自 {@link LadderSettings}（后台可调）。</p>
 *
 * <p><b>幂等 / 并发</b>：{@link #settleContest} 先以 {@code ladder_settled_contest}
 * 占位（{@code ON CONFLICT DO NOTHING}），认领成功才写明细；整场在单个事务内完成，
 * 崩溃回滚后下次可重来，并发只有一方赢。</p>
 */
@Service
public class LadderSettler {

    private static final int MAX_DETAIL_ROWS = 100;

    private final ContestMapper contestMapper;
    private final RankingService rankingService;
    private final LadderSettings ladderSettings;
    private final UserRatingMapper userRatingMapper;
    private final RatingChangeMapper ratingChangeMapper;
    private final LadderSettledContestMapper settledMapper;

    public LadderSettler(ContestMapper contestMapper,
                         RankingService rankingService,
                         LadderSettings ladderSettings,
                         UserRatingMapper userRatingMapper,
                         RatingChangeMapper ratingChangeMapper,
                         LadderSettledContestMapper settledMapper) {
        this.contestMapper = contestMapper;
        this.rankingService = rankingService;
        this.ladderSettings = ladderSettings;
        this.userRatingMapper = userRatingMapper;
        this.ratingChangeMapper = ratingChangeMapper;
        this.settledMapper = settledMapper;
    }

    /** 加载参数快照。 */
    public LadderSettings.Config config() {
        return ladderSettings.load();
    }

    /**
     * 待结算比赛：已结束、未删除、计入天梯、且（可选）尚未结算；按结束时间升序。
     *
     * @param includeSettled true = 忽略「已结算」过滤（重算用）
     */
    public List<Contest> pendingContests(LadderSettings.Config c, boolean includeSettled) {
        LambdaQueryWrapper<Contest> qw = new LambdaQueryWrapper<>();
        qw.eq(Contest::getDeleted, false);
        qw.eq(Contest::getLadderEnabled, true);
        qw.le(Contest::getEndAt, OffsetDateTime.now());
        if (!c.includeKinds.isEmpty()) {
            qw.in(Contest::getKind, c.includeKinds);
        }
        if (!c.rules.isEmpty()) {
            List<String> upper = new ArrayList<>();
            for (String r : c.rules) {
                upper.add(r.toUpperCase(Locale.ROOT));
            }
            qw.in(Contest::getRule, upper);
        }
        if (!includeSettled) {
            qw.notInSql(Contest::getId, "SELECT contest_id FROM ladder_settled_contest");
        }
        qw.orderByAsc(Contest::getEndAt);
        return contestMapper.selectList(qw);
    }

    /**
     * 结算单场比赛（独立事务）。已结算则直接返回 false。
     *
     * @return 是否真正产生了积分变化
     */
    @Transactional
    public boolean settleContest(Contest contest, LadderSettings.Config c) {
        if (!c.enabled) {
            return false;
        }
        RankingVO rk = rankingService.rankingInternal(contest.getId());
        List<RankingRowVO> submitters = submittersOf(rk);
        int n = submitters.size();
        if (n < c.minParticipants) {
            settledMapper.claim(contest.getId(), n, false,
                    "参赛人数不足（" + n + " < " + c.minParticipants + "）");
            return false;
        }
        if (settledMapper.claim(contest.getId(), n, true, null) == 0) {
            // 已被并发结算
            return false;
        }
        writeSettlement(contest, c, submitters);
        return true;
    }

    /**
     * 全量重算：清空天梯数据，按结束时间顺序从零重建。仅管理员。
     */
    @Transactional
    public RecomputeSummary recompute() {
        LadderSettings.Config c = ladderSettings.load();
        ratingChangeMapper.delete(new LambdaQueryWrapper<>());
        settledMapper.delete(new LambdaQueryWrapper<>());
        userRatingMapper.delete(new LambdaQueryWrapper<>());

        List<Contest> candidates = pendingContests(c, true);
        int applied = 0;
        int skipped = 0;
        int rows = 0;
        for (Contest contest : candidates) {
            RankingVO rk = rankingService.rankingInternal(contest.getId());
            List<RankingRowVO> submitters = submittersOf(rk);
            int n = submitters.size();
            if (n < c.minParticipants) {
                settledMapper.claim(contest.getId(), n, false,
                        "参赛人数不足（" + n + " < " + c.minParticipants + "）");
                skipped++;
                continue;
            }
            settledMapper.claim(contest.getId(), n, true, null);
            writeSettlement(contest, c, submitters);
            applied++;
            rows += n;
        }
        int rated = Math.toIntExact(userRatingMapper.selectCount(new LambdaQueryWrapper<>()));
        return new RecomputeSummary(candidates.size(), applied, skipped, rows, rated);
    }

    // ------------------------------------------------------------------
    // 内部
    // ------------------------------------------------------------------

    /** 榜单行中「确实提交过」的人，且保持榜单排序（= 名次）。 */
    private static List<RankingRowVO> submittersOf(RankingVO rk) {
        List<RankingRowVO> out = new ArrayList<>();
        for (RankingRowVO row : rk.getRows()) {
            if (row.getCells() == null || row.getCells().isEmpty()) {
                continue;
            }
            boolean submitted = false;
            for (RankingCellVO cell : row.getCells()) {
                if (cell != null && cell.getAttempts() != null && cell.getAttempts() > 0) {
                    submitted = true;
                    break;
                }
            }
            if (submitted) {
                out.add(row);
            }
        }
        return out;
    }

    /** 写入一场比赛的涨跌（调用方保证已认领且非空）。 */
    private void writeSettlement(Contest contest, LadderSettings.Config c, List<RankingRowVO> submitters) {
        int n = submitters.size();
        Set<Long> ids = new LinkedHashSet<>();
        for (RankingRowVO row : submitters) {
            ids.add(row.getUserId());
        }
        Map<Long, Integer> oldRatings = new HashMap<>();
        Map<Long, UserRating> existing = new HashMap<>();
        List<UserRating> rows = userRatingMapper.selectBatchIds(new ArrayList<>(ids));
        for (UserRating r : rows) {
            existing.put(r.getUserId(), r);
        }
        for (Long uid : ids) {
            UserRating r = existing.get(uid);
            oldRatings.put(uid, (r == null || r.getRating() == null) ? c.initialRating : r.getRating());
        }

        OffsetDateTime now = OffsetDateTime.now();
        List<RatingChange> changes = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            RankingRowVO row = submitters.get(i);
            Long uid = row.getUserId();
            int oldR = oldRatings.get(uid);
            double actual = n > 1 ? (double) (n - 1 - i) / (n - 1) : 0.5;
            double expected = 0.0;
            if (n > 1) {
                for (int j = 0; j < n; j++) {
                    if (j == i) {
                        continue;
                    }
                    int rj = oldRatings.get(submitters.get(j).getUserId());
                    expected += 1.0 / (1.0 + Math.pow(10.0, (rj - oldR) / 400.0));
                }
                expected /= (n - 1);
            } else {
                expected = 0.5;
            }
            int delta = (int) Math.round(c.k * (actual - expected));
            int newR = c.clamp(oldR + delta);

            RatingChange ch = new RatingChange();
            ch.setUserId(uid);
            ch.setContestId(contest.getId());
            ch.setOldRating(oldR);
            ch.setNewRating(newR);
            ch.setDelta(newR - oldR);
            ch.setRank(i + 1);
            ch.setParticipants(n);
            ch.setComputedAt(now);
            changes.add(ch);

            UserRating ur = existing.get(uid);
            if (ur == null) {
                ur = new UserRating();
                ur.setUserId(uid);
                ur.setRating(newR);
                ur.setContestsCount(1);
                ur.setLastContestId(contest.getId());
                ur.setUpdatedAt(now);
                userRatingMapper.insert(ur);
            } else {
                ur.setRating(newR);
                ur.setContestsCount((ur.getContestsCount() == null ? 0 : ur.getContestsCount()) + 1);
                ur.setLastContestId(contest.getId());
                ur.setUpdatedAt(now);
                userRatingMapper.updateById(ur);
            }
        }
        for (RatingChange ch : changes) {
            ratingChangeMapper.insert(ch);
        }
    }

    /** 重算结果（内部汇总，供 RatingService 转 VO）。 */
    public record RecomputeSummary(int candidates, int applied, int skipped, int changeRows, int ratedUsers) {
    }
}
