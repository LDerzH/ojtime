package com.ojtime.web.ladder;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.ojtime.web.audit.Audit;
import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.auth.perm.RealnameMasker;
import com.ojtime.web.contest.entity.Contest;
import com.ojtime.web.contest.mapper.ContestMapper;
import com.ojtime.web.ladder.dto.LadderMeVO;
import com.ojtime.web.ladder.dto.LadderRowVO;
import com.ojtime.web.ladder.dto.LadderVO;
import com.ojtime.web.ladder.dto.RatingChangeVO;
import com.ojtime.web.ladder.dto.RecomputeResultVO;
import com.ojtime.web.ladder.entity.RatingChange;
import com.ojtime.web.ladder.entity.UserRating;
import com.ojtime.web.ladder.mapper.RatingChangeMapper;
import com.ojtime.web.ladder.mapper.UserRatingMapper;
import com.ojtime.web.record.entity.User;
import com.ojtime.web.record.mapper.UserMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 天梯服务：榜单读取 + 「我的天梯」 + 惰性结算编排 + 管理端重算。
 *
 * <p><b>结算时机</b>：采用「查询时惰性结算」——每次读取天梯（榜 / 我的）先扫描「已结束但未结算」
 * 的比赛按结束时间顺序补结算（{@link LadderSettler#settleContest}），幂等且无需定时任务；
 * 另有管理端 {@code POST /api/admin/ladder/recompute} 支持全量重算。</p>
 */
@Service
public class RatingService {

    private static final Logger log = LoggerFactory.getLogger(RatingService.class);

    private final LadderSettler settler;
    private final UserRatingMapper userRatingMapper;
    private final RatingChangeMapper ratingChangeMapper;
    private final UserMapper userMapper;
    private final ContestMapper contestMapper;
    private final RealnameMasker realnameMasker;

    /** 惰性结算互斥（同一实例内避免并发重复扫描）。 */
    private final Object settleLock = new Object();

    public RatingService(LadderSettler settler,
                         UserRatingMapper userRatingMapper,
                         RatingChangeMapper ratingChangeMapper,
                         UserMapper userMapper,
                         ContestMapper contestMapper,
                         RealnameMasker realnameMasker) {
        this.settler = settler;
        this.userRatingMapper = userRatingMapper;
        this.ratingChangeMapper = ratingChangeMapper;
        this.userMapper = userMapper;
        this.contestMapper = contestMapper;
        this.realnameMasker = realnameMasker;
    }

    // ------------------------------------------------------------------
    // 天梯榜
    // ------------------------------------------------------------------

    public LadderVO ladder(long page, long size) {
        ensureSettled();
        LadderSettings.Config c = settler.config();

        long p = Math.max(1, page);
        long s = Math.min(Math.max(1, size), 100);
        Page<UserRating> result = userRatingMapper.selectPage(new Page<>(p, s),
                new LambdaQueryWrapper<UserRating>()
                        .orderByDesc(UserRating::getRating)
                        .orderByAsc(UserRating::getUserId));

        LadderVO vo = new LadderVO();
        vo.setPage(result.getCurrent());
        vo.setSize(result.getSize());
        vo.setTotal(result.getTotal());
        vo.setGeneratedAt(OffsetDateTime.now().toString());
        vo.setTiers(c.tiers);
        vo.setNote(c.note);

        List<UserRating> records = result.getRecords();
        Set<Long> ids = new HashSet<>();
        for (UserRating r : records) {
            ids.add(r.getUserId());
        }
        Map<Long, User> userMap = loadUserMap(ids);
        Map<Long, RatingChange> lastMap = loadLastChanges(ids);
        CurrentUser cu = AuthUtils.currentUser();

        int rank = (int) ((p - 1) * s) + 1;
        for (UserRating r : records) {
            LadderRowVO row = new LadderRowVO();
            row.setRank(rank++);
            row.setUserId(r.getUserId());
            User u = userMap.get(r.getUserId());
            row.setUsername(u == null ? null : u.getUsername());
            row.setRealname(realnameMasker.mask(u == null ? null : u.getRealname(), r.getUserId(), cu));
            int rating = r.getRating() == null ? c.initialRating : r.getRating();
            row.setRating(rating);
            var tier = c.tierOf(rating);
            if (tier != null) {
                row.setTier(tier.getName());
                row.setTierColor(tier.getColor());
            }
            row.setContestsCount(r.getContestsCount());
            row.setLastContestId(r.getLastContestId());
            RatingChange lc = lastMap.get(r.getUserId());
            if (lc != null) {
                row.setLastDelta(lc.getDelta());
                row.setLastChangeAt(lc.getComputedAt() == null ? null : lc.getComputedAt().toString());
            }
            vo.getRows().add(row);
        }
        return vo;
    }

    // ------------------------------------------------------------------
    // 我的天梯
    // ------------------------------------------------------------------

    public LadderMeVO me() {
        CurrentUser cu = AuthUtils.requireUser();
        ensureSettled();
        LadderSettings.Config c = settler.config();

        UserRating ur = userRatingMapper.selectById(cu.id());
        int rating = (ur == null || ur.getRating() == null) ? c.initialRating : ur.getRating();
        int totalRated = Math.toIntExact(userRatingMapper.selectCount(new LambdaQueryWrapper<>()));

        LadderMeVO vo = new LadderMeVO();
        vo.setUserId(cu.id());
        vo.setUsername(cu.username());
        vo.setInitialRating(c.initialRating);
        vo.setRating(rating);
        vo.setContestsCount(ur == null ? 0 : (ur.getContestsCount() == null ? 0 : ur.getContestsCount()));
        vo.setTotalRated(totalRated);
        vo.setRanked(ur != null);
        var tier = c.tierOf(rating);
        if (tier != null) {
            vo.setTier(tier.getName());
            vo.setTierColor(tier.getColor());
        }
        vo.setNote(c.note);

        User meRow = userMapper.selectById(cu.id());
        vo.setRealname(realnameMasker.mask(meRow == null ? null : meRow.getRealname(), cu.id(), cu));

        if (ur != null) {
            // 名次：比我分高的人数 + 同分且 user_id 比我小的人数 + 1（与榜单排序一致）
            Long higher = userRatingMapper.selectCount(new LambdaQueryWrapper<UserRating>()
                    .gt(UserRating::getRating, rating));
            Long sameBefore = userRatingMapper.selectCount(new LambdaQueryWrapper<UserRating>()
                    .eq(UserRating::getRating, rating)
                    .lt(UserRating::getUserId, cu.id()));
            vo.setRank((int) (higher + sameBefore + 1));
        }

        List<RatingChange> cs = ratingChangeMapper.selectList(new LambdaQueryWrapper<RatingChange>()
                .eq(RatingChange::getUserId, cu.id())
                .orderByDesc(RatingChange::getId)
                .last("LIMIT 100"));
        vo.setChanges(toChangeVOs(cs));
        return vo;
    }

    // ------------------------------------------------------------------
    // 管理端重算
    // ------------------------------------------------------------------

    @Audit(action = "ladder.recompute", targetType = "ladder")
    public RecomputeResultVO recompute() {
        PermissionService.require(PermKeys.SYSTEM_SETTING, "仅管理员可重算天梯");
        synchronized (settleLock) {
            LadderSettler.RecomputeSummary s = settler.recompute();
            RecomputeResultVO vo = new RecomputeResultVO();
            vo.setCandidateContests(s.candidates());
            vo.setAppliedContests(s.applied());
            vo.setSkippedContests(s.skipped());
            vo.setChangeRows(s.changeRows());
            vo.setRatedUsers(s.ratedUsers());
            vo.setGeneratedAt(OffsetDateTime.now().toString());
            return vo;
        }
    }

    // ------------------------------------------------------------------
    // 内部
    // ------------------------------------------------------------------

    /** 惰性结算：把「已结束未结算」的比赛补齐；失败逐场隔离，不阻塞读。 */
    private void ensureSettled() {
        synchronized (settleLock) {
            LadderSettings.Config c = settler.config();
            if (!c.enabled) {
                return;
            }
            List<Contest> pending = settler.pendingContests(c, false);
            for (Contest contest : pending) {
                try {
                    settler.settleContest(contest, c);
                } catch (Exception e) {
                    log.warn("天梯结算失败 contestId={}: {}", contest.getId(), e.getMessage());
                }
            }
        }
    }

    private Map<Long, User> loadUserMap(Set<Long> ids) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        Map<Long, User> map = new HashMap<>();
        for (User u : userMapper.selectBatchIds(new ArrayList<>(ids))) {
            map.put(u.getId(), u);
        }
        return map;
    }

    /** 每个用户的最近一条涨跌（页内批量）。 */
    private Map<Long, RatingChange> loadLastChanges(Set<Long> ids) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        Map<Long, RatingChange> map = new LinkedHashMap<>();
        List<RatingChange> list = ratingChangeMapper.selectList(new LambdaQueryWrapper<RatingChange>()
                .in(RatingChange::getUserId, ids)
                .orderByDesc(RatingChange::getId));
        for (RatingChange ch : list) {
            map.putIfAbsent(ch.getUserId(), ch);
        }
        return map;
    }

    private List<RatingChangeVO> toChangeVOs(List<RatingChange> changes) {
        List<RatingChangeVO> out = new ArrayList<>();
        if (changes.isEmpty()) {
            return out;
        }
        Set<Long> contestIds = new HashSet<>();
        for (RatingChange ch : changes) {
            contestIds.add(ch.getContestId());
        }
        Map<Long, String> titleMap = new HashMap<>();
        for (Contest ct : contestMapper.selectBatchIds(new ArrayList<>(contestIds))) {
            titleMap.put(ct.getId(), ct.getTitle());
        }
        for (RatingChange ch : changes) {
            RatingChangeVO vo = new RatingChangeVO();
            vo.setContestId(ch.getContestId());
            vo.setContestTitle(titleMap.get(ch.getContestId()));
            vo.setOldRating(ch.getOldRating());
            vo.setNewRating(ch.getNewRating());
            vo.setDelta(ch.getDelta());
            vo.setRank(ch.getRank());
            vo.setParticipants(ch.getParticipants());
            vo.setComputedAt(ch.getComputedAt() == null ? null : ch.getComputedAt().toString());
            out.add(vo);
        }
        return out;
    }
}
