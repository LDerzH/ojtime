package com.ojtime.web.rating;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ojtime.web.audit.Audit;
import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.auth.perm.RealnameMasker;
import com.ojtime.web.rating.dto.DifficultyDetailVO;
import com.ojtime.web.rating.dto.FirstAcDifficultyRow;
import com.ojtime.web.rating.dto.MuteEventRow;
import com.ojtime.web.rating.dto.OjRatingDetailVO;
import com.ojtime.web.rating.dto.OjRatingEntryVO;
import com.ojtime.web.rating.dto.RatingEventRow;
import com.ojtime.web.rating.dto.RatingRow;
import com.ojtime.web.rating.dto.RecomputeResultVO;
import com.ojtime.web.rating.dto.UserIdCountRow;
import com.ojtime.web.rating.dto.UserViolationItemVO;
import com.ojtime.web.rating.dto.UserViolationVO;
import com.ojtime.web.rating.dto.ViolationEventRow;
import com.ojtime.web.rating.entity.OjRating;
import com.ojtime.web.rating.mapper.OjRatingMapper;
import com.ojtime.web.record.entity.User;
import com.ojtime.web.record.mapper.UserMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * OJ 积分服务：全量重算 + 积分榜 + 单用户构成明细。
 *
 * <p>公式见 {@code OJ积分-公式设计.md}；所有参数走 {@link OjRatingSettings}（后台可配）。
 * 全程 <b>fail-open</b>：算分异常只记日志，不拖垮站点读接口。</p>
 */
@Service
public class OjRatingService {

    private static final Logger log = LoggerFactory.getLogger(OjRatingService.class);

    private static final int MAX_LIMIT = 100;

    private final OjRatingMapper mapper;
    private final OjRatingSettings settings;
    private final UserMapper userMapper;
    private final RealnameMasker realnameMasker;
    private final ObjectMapper objectMapper;

    /** 重算互斥（避免并发全量重算互相覆盖）。 */
    private final Object recomputeLock = new Object();

    public OjRatingService(OjRatingMapper mapper,
                           OjRatingSettings settings,
                           UserMapper userMapper,
                           RealnameMasker realnameMasker,
                           ObjectMapper objectMapper) {
        this.mapper = mapper;
        this.settings = settings;
        this.userMapper = userMapper;
        this.realnameMasker = realnameMasker;
        this.objectMapper = objectMapper;
    }

    // ------------------------------------------------------------------
    // 对外：积分榜 / 明细
    // ------------------------------------------------------------------

    /** 积分榜（type 单一值 OJ 积分）；clazzId 非空 = 班内榜（班内重新编号）。 */
    public List<OjRatingEntryVO> ranking(int limit, Long clazzId) {
        return ranking(limit, 0, clazzId);
    }

    /** 分页版积分榜：取第 {@code offset+1} 名起的 {@code limit} 条（名次按 offset 连续编号）。 */
    public List<OjRatingEntryVO> ranking(int limit, int offset, Long clazzId) {
        OjRatingSettings.Cfg cfg = settings.load();
        if (!cfg.enabled()) {
            return List.of();
        }
        ensureComputed();
        int n = Math.min(Math.max(1, limit), MAX_LIMIT);
        int off = Math.max(0, offset);
        Long filter = (clazzId == null || clazzId <= 0L) ? null : clazzId;
        List<RatingRow> rows = mapper.topRating(n, off, filter);
        List<OjRatingEntryVO> out = new ArrayList<>(rows.size());

        // 批量查询用户作弊标记
        Set<Long> userIds = rows.stream().map(RatingRow::getUserId)
                .filter(java.util.Objects::nonNull).collect(java.util.stream.Collectors.toSet());
        Map<Long, Boolean> cheaterMap = new HashMap<>();
        if (!userIds.isEmpty()) {
            for (User u : userMapper.selectBatchIds(userIds)) {
                cheaterMap.put(u.getId(), Boolean.TRUE.equals(u.getFlaggedCheater()));
            }
        }

        int rank = off + 1;
        for (RatingRow row : rows) {
            OjRatingEntryVO vo = new OjRatingEntryVO();
            vo.setRank(rank++);
            vo.setUserId(row.getUserId());
            vo.setUsername(row.getUsername());
            vo.setRealname(realnameMasker.mask(row.getRealname(), row.getUserId()));
            vo.setValue(row.getDisplayValue() == null ? 0L : row.getDisplayValue());
            vo.setWindowProblemCount(row.getWindowProblemCount());
            // 优先用 DB 存的 tierKey（percentile 模式下计算好的），没有再回退按展示值算
            String tierKey = row.getTierKey();
            if (tierKey == null || tierKey.isBlank()) {
                tierKey = cfg.tierOf(vo.getValue());
            }
            vo.setTier(tierKey);
            vo.setPercentile(row.getPercentile());
            vo.setFlaggedCheater(cheaterMap.getOrDefault(row.getUserId(), false));
            out.add(vo);
        }
        return out;
    }

    /** 单用户构成明细（个人主页 / 我的积分）。 */
    public OjRatingDetailVO detail(Long userId) {
        OjRatingSettings.Cfg cfg = settings.load();
        OjRatingDetailVO vo = new OjRatingDetailVO();
        vo.setUserId(userId);
        vo.setEnabled(cfg.enabled());
        vo.setWindowDays(cfg.windowDays());
        vo.setNote(cfg.note());
        if (userId == null) {
            return vo;
        }
        User u = userMapper.selectById(userId);
        if (u != null) {
            vo.setUsername(u.getUsername());
            vo.setRealname(realnameMasker.mask(u.getRealname(), userId));
        }
        OjRating row = mapper.selectById(userId);
        if (row == null) {
            vo.setTotalScore(0d);
            vo.setDisplayValue(0L);
            vo.setProblemScore(0d);
            vo.setContestScore(0d);
            vo.setBehaviorScore(0d);
            vo.setViolationScore(0d);
            vo.setWindowProblemCount(0);
            vo.setActiveDays(0);
            vo.setTier(cfg.tierOf(0L, 100.0));
            return vo;
        }
        vo.setTotalScore(row.getTotalScore());
        vo.setDisplayValue(row.getDisplayValue());
        vo.setProblemScore(row.getProblemScore());
        vo.setContestScore(row.getContestScore());
        vo.setBehaviorScore(row.getBehaviorScore());
        vo.setViolationScore(row.getViolationScore());
        vo.setWindowProblemCount(row.getWindowProblemCount());
        vo.setActiveDays(row.getActiveDays());
        vo.setContestRating(row.getContestRating());
        vo.setPercentile(row.getPercentile());
        // 优先用 DB 存的 tierKey
        String tierKey = row.getTierKey();
        if (tierKey == null || tierKey.isBlank()) {
            tierKey = cfg.tierOf(row.getDisplayValue(), row.getPercentile());
        }
        vo.setTier(tierKey);
        vo.setComputedAt(row.getComputedAt() == null ? null : row.getComputedAt().toString());
        vo.setDifficulties(parseDetail(row.getDetailJson()));
        return vo;
    }

    // ------------------------------------------------------------------
    // 全量重算
    // ------------------------------------------------------------------

    @Audit(action = "rating.recompute", targetType = "rating")
    @Transactional
    public RecomputeResultVO recompute() {
        return doRecompute(settings.load());
    }

    /** 表为空时惰性补算一次（fail-open）。 */
    private void ensureComputed() {
        try {
            Long cnt = mapper.selectCount(null);
            if (cnt != null && cnt > 0) {
                return;
            }
            synchronized (recomputeLock) {
                Long again = mapper.selectCount(null);
                if (again != null && again > 0) {
                    return;
                }
                doRecompute(settings.load());
            }
        } catch (Exception e) {
            log.warn("OJ 积分惰性重算失败（已忽略）: {}", e.toString());
        }
    }

    private RecomputeResultVO doRecompute(OjRatingSettings.Cfg cfg) {
        long t0 = System.currentTimeMillis();
        synchronized (recomputeLock) {
            // 1) 题目分：窗口内首次 AC 去重 → 用户 × 难度计数
            Map<Long, Map<Integer, Long>> byDifficulty = new LinkedHashMap<>();
            for (FirstAcDifficultyRow r : mapper.firstAcByDifficulty(cfg.windowDays())) {
                if (r.getUserId() == null) {
                    continue;
                }
                int key = r.getDifficulty() == null ? OjRatingSettings.NULL_DIFFICULTY : r.getDifficulty();
                byDifficulty.computeIfAbsent(r.getUserId(), k -> new LinkedHashMap<>())
                        .merge(key, r.getCnt() == null ? 0L : r.getCnt(), Long::sum);
            }

            // 2) 比赛分：天梯 rating
            Map<Long, Integer> ratings = new HashMap<>();
            if (cfg.contestEnabled()) {
                for (Map<String, Object> row : mapper.allRatings()) {
                    Object uid = row.get("user_id");
                    Object rt = row.get("rating");
                    if (uid instanceof Number un && rt instanceof Number rn) {
                        ratings.put(un.longValue(), rn.intValue());
                    }
                }
            }

            // 3) 行为分：近窗口活跃天数
            Map<Long, Integer> activeDays = new HashMap<>();
            if (cfg.behaviorEnabled()) {
                for (UserIdCountRow r : mapper.activeDays(cfg.windowDays())) {
                    if (r.getUserId() != null) {
                        activeDays.put(r.getUserId(), r.getCnt() == null ? 0 : r.getCnt().intValue());
                    }
                }
            }

            // 4) 违规扣分
            Map<Long, Double> violations = cfg.violationEnabled() ? computeViolations(cfg) : Map.of();

            // 5) 合并用户集合
            Set<Long> users = new LinkedHashSet<>();
            users.addAll(byDifficulty.keySet());
            users.addAll(ratings.keySet());
            users.addAll(activeDays.keySet());
            users.addAll(violations.keySet());

            // 6) 先计算每个用户的总分（用于排名 + 百分位）
            //    同时构建每用户的详细数据（后面落库用）
            Map<Long, UserRatingData> userData = new LinkedHashMap<>();
            for (Long uid : users) {
                Map<Integer, Long> dmap = byDifficulty.getOrDefault(uid, Map.of());
                double problem = 0d;
                int problemCount = 0;
                List<DifficultyDetailVO> details = new ArrayList<>();
                List<Map.Entry<Integer, Long>> sorted = new ArrayList<>(dmap.entrySet());
                sorted.sort(Comparator.comparingInt(e -> e.getKey() == null ? Integer.MAX_VALUE : e.getKey()));
                for (Map.Entry<Integer, Long> e : sorted) {
                    Integer d = (e.getKey() == null || e.getKey() == OjRatingSettings.NULL_DIFFICULTY) ? null : e.getKey();
                    long cnt = e.getValue() == null ? 0L : e.getValue();
                    double w = cfg.weightOf(d);
                    int N = cfg.thresholdOf(d);
                    double sc = OjRatingFormula.difficultyScore(w, cnt, N, cfg.alpha());
                    problem += sc;
                    problemCount += (int) cnt;
                    DifficultyDetailVO dd = new DifficultyDetailVO();
                    dd.setDifficulty(d);
                    dd.setCount((int) cnt);
                    dd.setWeight(w);
                    dd.setThreshold(N);
                    dd.setScore(round2(sc));
                    details.add(dd);
                }

                Integer rt = ratings.get(uid);
                double contest = (cfg.contestEnabled() && rt != null)
                        ? OjRatingFormula.contestScore(cfg.contestK(), rt, cfg.contestBase()) : 0d;
                int ad = activeDays.getOrDefault(uid, 0);
                double behavior = cfg.behaviorEnabled()
                        ? OjRatingFormula.behaviorScore(cfg.behaviorK(), ad, cfg.behaviorCapDays()) : 0d;
                double violation = cfg.violationEnabled() ? violations.getOrDefault(uid, 0d) : 0d;

                double total = Math.max(0d, problem + contest + behavior - violation);
                long display = cfg.displayOf(total);

                UserRatingData data = new UserRatingData();
                data.uid = uid;
                data.problem = round2(problem);
                data.contest = round2(contest);
                data.behavior = round2(behavior);
                data.violation = round2(violation);
                data.total = total;
                data.display = display;
                data.problemCount = problemCount;
                data.activeDays = ad;
                data.contestRating = rt;
                data.details = details;
                userData.put(uid, data);
            }

            // 7) 按 total_score 降序排名，计算百分位 + 段位
            List<UserRatingData> sortedList = new ArrayList<>(userData.values());
            sortedList.sort((a, b) -> {
                int cmp = Double.compare(b.total, a.total);
                if (cmp != 0) return cmp;
                cmp = Integer.compare(b.problemCount, a.problemCount);
                if (cmp != 0) return cmp;
                return Long.compare(a.uid, b.uid);
            });

            int totalUsers = sortedList.size();
            for (int i = 0; i < sortedList.size(); i++) {
                UserRatingData d = sortedList.get(i);
                // 百分位：(排名 - 1) / 总人数 × 100
                // 排名从 1 开始，第 1 名 percentile=0
                double percentile = totalUsers > 0 ? (i * 100.0) / totalUsers : 0.0;
                // 保留 2 位小数
                d.percentile = Math.round(percentile * 100.0) / 100.0;
                d.tierKey = cfg.tierOf(d.display, d.percentile);
            }

            // 8) 落库（幂等覆盖）
            mapper.clearAll();
            OffsetDateTime now = OffsetDateTime.now();
            int written = 0;
            for (UserRatingData data : sortedList) {
                OjRating row = new OjRating();
                row.setUserId(data.uid);
                row.setProblemScore(data.problem);
                row.setContestScore(data.contest);
                row.setBehaviorScore(data.behavior);
                row.setViolationScore(data.violation);
                row.setTotalScore(data.total);
                row.setDisplayValue(data.display);
                row.setWindowProblemCount(data.problemCount);
                row.setActiveDays(data.activeDays);
                row.setContestRating(data.contestRating);
                row.setPercentile(data.percentile);
                row.setTierKey(data.tierKey);
                row.setDetailJson(writeDetail(data.details));
                row.setComputedAt(now);
                mapper.insert(row);
                written++;
            }

            RecomputeResultVO vo = new RecomputeResultVO();
            vo.setUsers(written);
            vo.setWindowDays(cfg.windowDays());
            vo.setComputedAt(now.toString());
            vo.setElapsedMs(System.currentTimeMillis() - t0);
            log.info("OJ 积分全量重算完成：{} 用户，窗口 {} 天，用时 {}ms",
                    written, cfg.windowDays(), vo.getElapsedMs());
            return vo;
        }
    }

    /** 重算中间数据结构（每用户）。 */
    private static class UserRatingData {
        long uid;
        double problem;
        double contest;
        double behavior;
        double violation;
        double total;
        long display;
        int problemCount;
        int activeDays;
        Integer contestRating;
        List<DifficultyDetailVO> details;
        double percentile;
        String tierKey;
    }

    /**
     * 单用户违规事件的当前扣分明细（只读；权限 {@code system.setting}）。
     *
     * <p>不落库、不触发重算：复用 {@link #computeViolations} 同款三类事件源与
     * {@link #decayed} 衰减口径，按 userId 过滤后逐条给出原始单价与衰减后当前扣分。
     * 反 AI 违规不纳入（与全站口径一致）。单价为 0 的事件仍展示，当前扣分即为 0。</p>
     */
    public UserViolationVO userViolations(Long userId) {
        PermissionService.require(PermKeys.SYSTEM_SETTING, "仅管理员可查看违规扣分明细");
        return violationDetails(userId);
    }

    public UserViolationVO myViolations() {
        return violationDetails(AuthUtils.requireUser().id());
    }

    private UserViolationVO violationDetails(Long userId) {
        UserViolationVO vo = new UserViolationVO();
        vo.setUserId(userId);
        if (userId == null) {
            return vo;
        }
        OjRatingSettings.Cfg cfg = settings.load();
        OffsetDateTime now = OffsetDateTime.now();
        double textPen = OjRatingSettings.penalty(cfg.violationPenalties(), "sensitiveText");
        double imagePen = OjRatingSettings.penalty(cfg.violationPenalties(), "sensitiveImage");
        double mutePen = OjRatingSettings.penalty(cfg.violationPenalties(), "mute");
        double reportPen = OjRatingSettings.penalty(cfg.violationPenalties(), "report");

        List<UserViolationItemVO> items = new ArrayList<>();

        // 敏感词命中：按 source=image 区分图片 / 文本单价（与 computeViolations 写法一致）
        for (ViolationEventRow e : mapper.sensitiveHits(userId)) {
            boolean image = e.getSource() != null && "image".equals(e.getSource().toLowerCase());
            double pen = image ? imagePen : textPen;
            UserViolationItemVO item = new UserViolationItemVO();
            item.setType(image ? "sensitiveImage" : "sensitiveText");
            item.setReason(image ? "图片敏感词命中" : "文本敏感词命中");
            item.setTriggerLocation(withEventId(hitLocation(e.getScope()), e.getEventId()));
            item.setEventTime(e.getCreatedAt());
            item.setOriginalPenalty(round2(pen));
            item.setCurrentPenalty(round2(decayed(pen, cfg, e.getCreatedAt(), now)));
            items.add(item);
        }

        // 禁言事件
        for (MuteEventRow e : mapper.mutes(userId)) {
            UserViolationItemVO item = new UserViolationItemVO();
            item.setType("mute");
            item.setReason("禁言处罚");
            item.setTriggerLocation(withEventId(muteLocation(e.getScope()), e.getEventId()));
            item.setEventTime(e.getMutedAt());
            item.setOriginalPenalty(round2(mutePen));
            item.setCurrentPenalty(round2(decayed(mutePen, cfg, e.getMutedAt(), now)));
            items.add(item);
        }

        // 举报成立（归属被举报内容作者）
        for (RatingEventRow e : mapper.resolvedReports(userId)) {
            UserViolationItemVO item = new UserViolationItemVO();
            item.setType("report");
            item.setReason("举报成立（被举报内容已处理）");
            String target = "reply".equals(e.getTargetType()) ? "讨论回复" : "讨论帖";
            String discussion = e.getDiscussionTitle() == null || e.getDiscussionTitle().isBlank()
                    ? "" : " · " + e.getDiscussionTitle();
            item.setTriggerLocation(withEventId(target, e.getTargetId()) + discussion);
            item.setEventTime(e.getCreatedAt());
            item.setOriginalPenalty(round2(reportPen));
            item.setCurrentPenalty(round2(decayed(reportPen, cfg, e.getCreatedAt(), now)));
            items.add(item);
        }

        // 发生时间倒序（null 排最后）
        items.sort(Comparator.comparing(UserViolationItemVO::getEventTime,
                Comparator.nullsLast(Comparator.reverseOrder())));
        double total = items.stream()
                .mapToDouble(i -> i.getCurrentPenalty() == null ? 0d : i.getCurrentPenalty())
                .sum();
        vo.setItems(items);
        vo.setTotalCurrentPenalty(round2(total));
        return vo;
    }

    private static String withEventId(String location, Long id) {
        return id == null ? location : location + " #" + id;
    }

    private static String hitLocation(String scope) {
        if (scope == null || scope.isBlank()) return "来源未记录";
        return switch (scope) {
            case "post", "discussion", "reply" -> "讨论区发帖或回复";
            case "solution" -> "题解";
            case "pm" -> "站内私信";
            case "announcement" -> "公告";
            case "file" -> "文件";
            case "report" -> "举报";
            case "paste" -> "云剪贴板";
            default -> scope;
        };
    }

    private String muteLocation(String scope) {
        if (scope == null || scope.isBlank()) return "禁言记录";
        try {
            var scopes = objectMapper.readValue(scope, String[].class);
            if (scopes == null || scopes.length == 0) return "禁言记录";
            return java.util.Arrays.stream(scopes)
                    .map(com.ojtime.web.message.mute.MuteScope::labelZh)
                    .collect(java.util.stream.Collectors.joining("、"));
        } catch (com.fasterxml.jackson.core.JsonProcessingException ignored) {
            return "禁言记录";
        }
    }

    private Map<Long, Double> computeViolations(OjRatingSettings.Cfg cfg) {
        Map<Long, Double> out = new HashMap<>();
        OffsetDateTime now = OffsetDateTime.now();
        double textPen = OjRatingSettings.penalty(cfg.violationPenalties(), "sensitiveText");
        double imagePen = OjRatingSettings.penalty(cfg.violationPenalties(), "sensitiveImage");
        for (ViolationEventRow e : mapper.sensitiveHits(null)) {
            if (e.getUserId() == null) {
                continue;
            }
            String src = e.getSource() == null ? "text" : e.getSource().toLowerCase();
            double pen = "image".equals(src) ? imagePen : textPen;
            if (pen <= 0) {
                continue;
            }
            out.merge(e.getUserId(), decayed(pen, cfg, e.getCreatedAt(), now), Double::sum);
        }
        double mutePen = OjRatingSettings.penalty(cfg.violationPenalties(), "mute");
        if (mutePen > 0) {
            for (MuteEventRow e : mapper.mutes(null)) {
                if (e.getUserId() != null) {
                    out.merge(e.getUserId(), decayed(mutePen, cfg, e.getMutedAt(), now), Double::sum);
                }
            }
        }
        double reportPen = OjRatingSettings.penalty(cfg.violationPenalties(), "report");
        if (reportPen > 0) {
            for (RatingEventRow e : mapper.resolvedReports(null)) {
                if (e.getUserId() != null) {
                    out.merge(e.getUserId(), decayed(reportPen, cfg, e.getCreatedAt(), now), Double::sum);
                }
            }
        }
        return out;
    }

    private double decayed(double penalty, OjRatingSettings.Cfg cfg, OffsetDateTime at, OffsetDateTime now) {
        long months = 0;
        if (at != null) {
            months = Math.max(0, ChronoUnit.MONTHS.between(at, now));
        }
        return OjRatingFormula.decayedPenalty(penalty, cfg.violationDecayPerMonth(), months);
    }

    private String writeDetail(List<DifficultyDetailVO> details) {
        try {
            return objectMapper.writeValueAsString(details);
        } catch (Exception e) {
            return "[]";
        }
    }

    private List<DifficultyDetailVO> parseDetail(String json) {
        if (json == null || json.isBlank()) {
            return new ArrayList<>();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<>() {
            });
        } catch (Exception e) {
            return new ArrayList<>();
        }
    }

    private static double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }
}
