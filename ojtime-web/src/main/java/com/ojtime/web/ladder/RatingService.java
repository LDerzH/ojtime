package com.ojtime.web.ladder;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.ojtime.web.audit.Audit;
import com.ojtime.web.duel.DuelRules;
import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.auth.perm.RealnameMasker;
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
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 对战天梯榜与个人对战计分记录。 */
@Service
public class RatingService {

    private static final String NOTE = "天梯只统计正式排位对战。对战按胜负和双方赛前天梯分结算 Elo，前 5 场为定级赛，第 5 场结算后显示天梯分、段位和排名。";

    private final LadderSettings ladderSettings;
    private final UserRatingMapper userRatingMapper;
    private final RatingChangeMapper ratingChangeMapper;
    private final UserMapper userMapper;
    private final RealnameMasker realnameMasker;

    public RatingService(LadderSettings ladderSettings,
                         UserRatingMapper userRatingMapper,
                         RatingChangeMapper ratingChangeMapper,
                         UserMapper userMapper,
                         RealnameMasker realnameMasker) {
        this.ladderSettings = ladderSettings;
        this.userRatingMapper = userRatingMapper;
        this.ratingChangeMapper = ratingChangeMapper;
        this.userMapper = userMapper;
        this.realnameMasker = realnameMasker;
    }

    // ------------------------------------------------------------------
    // 天梯榜
    // ------------------------------------------------------------------

    private static LambdaQueryWrapper<UserRating> rankedPlayers() {
        return new LambdaQueryWrapper<UserRating>()
                .ge(UserRating::getContestsCount, DuelRules.PLACEMENT_MATCHES);
    }

    public LadderVO ladder(long page, long size) {
        LadderSettings.Config c = ladderSettings.load();

        long p = Math.max(1, page);
        long s = Math.min(Math.max(1, size), 100);
        Page<UserRating> result = userRatingMapper.selectPage(new Page<>(p, s),
                rankedPlayers()
                        .orderByDesc(UserRating::getRating)
                        .orderByAsc(UserRating::getUserId));

        LadderVO vo = new LadderVO();
        vo.setPage(result.getCurrent());
        vo.setSize(result.getSize());
        vo.setTotal(result.getTotal());
        vo.setGeneratedAt(OffsetDateTime.now().toString());
        vo.setTiers(c.tiers);
        vo.setNote(NOTE);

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
            int rating = r.getRating() == null ? DuelRules.INITIAL_RATING : r.getRating();
            row.setRating(rating);
            var tier = c.tierOf(rating, r.getContestsCount());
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
        LadderSettings.Config c = ladderSettings.load();

        UserRating ur = userRatingMapper.selectById(cu.id());
        int rating = (ur == null || ur.getRating() == null) ? DuelRules.INITIAL_RATING : ur.getRating();
        int totalRated = Math.toIntExact(userRatingMapper.selectCount(rankedPlayers()));

        LadderMeVO vo = new LadderMeVO();
        vo.setUserId(cu.id());
        vo.setUsername(cu.username());
        vo.setContestsCount(ur == null ? 0 : (ur.getContestsCount() == null ? 0 : ur.getContestsCount()));
        vo.setTotalRated(totalRated);
        vo.setRanked(vo.getContestsCount() >= DuelRules.PLACEMENT_MATCHES);
        var tier = c.tierOf(rating, vo.getContestsCount());
        if (tier != null) {
            vo.setTier(tier.getName());
            vo.setTierColor(tier.getColor());
        }
        vo.setNote(NOTE);

        User meRow = userMapper.selectById(cu.id());
        vo.setRealname(realnameMasker.mask(meRow == null ? null : meRow.getRealname(), cu.id(), cu));

        if (!vo.getRanked()) return vo;
        vo.setInitialRating(DuelRules.INITIAL_RATING);
        vo.setRating(rating);
        {
            // 名次：比我分高的人数 + 同分且 user_id 比我小的人数 + 1（与榜单排序一致）
            Long higher = userRatingMapper.selectCount(rankedPlayers()
                    .gt(UserRating::getRating, rating));
            Long sameBefore = userRatingMapper.selectCount(rankedPlayers()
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
        throw new IllegalArgumentException("普通比赛已停止计入天梯，无法按旧比赛重算");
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
        for (RatingChange ch : changes) {
            RatingChangeVO vo = new RatingChangeVO();
            vo.setContestId(ch.getContestId());
            vo.setContestTitle("对战 #" + ch.getContestId());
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
