package com.ojtime.web.rating;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ojtime.web.auth.perm.RealnameMasker;
import com.ojtime.web.rating.dto.FirstAcDifficultyRow;
import com.ojtime.web.rating.dto.OjRatingDetailVO;
import com.ojtime.web.rating.dto.RatingRow;
import com.ojtime.web.rating.dto.UserIdCountRow;
import com.ojtime.web.rating.dto.ViolationEventRow;
import com.ojtime.web.rating.entity.OjRating;
import com.ojtime.web.rating.mapper.OjRatingMapper;
import com.ojtime.web.record.entity.User;
import com.ojtime.web.record.mapper.UserMapper;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** OJ 积分服务单测（Mockito）：各分项 / 曲线展示 / 分档 / 兜底 / 明细。 */
class OjRatingServiceTest {

    private static List<OjRatingSettings.Cfg.Tier> tiers() {
        return List.of(
                new OjRatingSettings.Cfg.Tier("red", 99),
                new OjRatingSettings.Cfg.Tier("orange", 199),
                new OjRatingSettings.Cfg.Tier("yellow", 299),
                new OjRatingSettings.Cfg.Tier("green", 399),
                new OjRatingSettings.Cfg.Tier("cyan", 549),
                new OjRatingSettings.Cfg.Tier("blue", 699),
                new OjRatingSettings.Cfg.Tier("purple", 849),
                new OjRatingSettings.Cfg.Tier("black", 1000));
    }

    private static List<OjRatingSettings.Cfg.PercentileTier> percentileTiers() {
        return List.of(
                new OjRatingSettings.Cfg.PercentileTier("black", 3),
                new OjRatingSettings.Cfg.PercentileTier("purple", 10),
                new OjRatingSettings.Cfg.PercentileTier("blue", 25),
                new OjRatingSettings.Cfg.PercentileTier("cyan", 45),
                new OjRatingSettings.Cfg.PercentileTier("green", 65),
                new OjRatingSettings.Cfg.PercentileTier("yellow", 80),
                new OjRatingSettings.Cfg.PercentileTier("orange", 92),
                new OjRatingSettings.Cfg.PercentileTier("red", 100));
    }

    /** mode=curve 时 scale 无效；mode=linear 时用 scale（兼容旧行为）。段位固定分数线模式（旧逻辑）。 */
    private static OjRatingSettings.Cfg cfg(String mode, double scale, boolean behavior, boolean violation) {
        Map<Integer, Double> w = Map.ofEntries(Map.entry(0, 8d), Map.entry(1, 15d), Map.entry(2, 26d),
                Map.entry(3, 47d), Map.entry(4, 85d), Map.entry(5, 150d), Map.entry(6, 270d),
                Map.entry(7, 490d), Map.entry(8, 880d), Map.entry(9, 1580d), Map.entry(10, 2850d));
        Map<Integer, Integer> n = Map.ofEntries(Map.entry(0, 15), Map.entry(1, 40), Map.entry(2, 30),
                Map.entry(3, 30), Map.entry(4, 25), Map.entry(5, 25), Map.entry(6, 25),
                Map.entry(7, 20), Map.entry(8, 15), Map.entry(9, 10), Map.entry(10, 6));
        return new OjRatingSettings.Cfg(true, 365, 8d, 1.8d, w, 25, n, 40, 1.0d, 15d,
                true, 5d, 1200, behavior, 5d, 100, violation,
                Map.of("sensitiveText", 20d, "sensitiveImage", 20d, "mute", 50d, "report", 30d),
                0.9d, scale, 0, mode, 1000d, 3000d, 0.95d, 2.0d, 65d, 230d, 9999d,
                "fixed", tiers(), percentileTiers(), "0 3 * * *", "n");
    }

    private static FirstAcDifficultyRow fa(long uid, Integer d, long cnt) {
        FirstAcDifficultyRow r = new FirstAcDifficultyRow();
        r.setUserId(uid);
        r.setDifficulty(d);
        r.setCnt(cnt);
        return r;
    }

    private static RatingRow rating(long uid, String name, double total, long display, int cnt) {
        RatingRow r = new RatingRow();
        r.setUserId(uid);
        r.setUsername(name);
        r.setRealname(name);
        r.setTotalScore(total);
        r.setDisplayValue(display);
        r.setWindowProblemCount(cnt);
        return r;
    }

    private OjRatingService serviceWith(OjRatingMapper mapper, OjRatingSettings settings,
                                       UserMapper userMapper, ObjectMapper om) {
        RealnameMasker masker = mock(RealnameMasker.class);
        return new OjRatingService(mapper, settings, userMapper, masker, om);
    }

    private static List<OjRating> captureInserted(OjRatingMapper mapper) throws Exception {
        ArgumentCaptor<OjRating> cap = ArgumentCaptor.forClass(OjRating.class);
        verify(mapper, atLeastOnce()).insert(cap.capture());
        return cap.getAllValues();
    }

    // ---------------- 总分 = 题目分 + 比赛分 ----------------

    @Test
    void 题目分与比赛分相加且线性缩放兼容() throws Exception {
        OjRatingMapper mapper = mock(OjRatingMapper.class);
        OjRatingSettings settings = mock(OjRatingSettings.class);
        UserMapper userMapper = mock(UserMapper.class);
        when(settings.load()).thenReturn(cfg("linear", 1.0, false, false));

        when(mapper.firstAcByDifficulty(anyInt()))
                .thenReturn(List.of(fa(1, 1, 10), fa(1, 7, 10)));
        Map<String, Object> rt = new LinkedHashMap<>();
        rt.put("user_id", 1L);
        rt.put("rating", 1500);
        when(mapper.allRatings()).thenReturn(List.of(rt));

        OjRatingService svc = serviceWith(mapper, settings, userMapper, new ObjectMapper());
        svc.recompute();

        List<OjRating> rows = captureInserted(mapper);
        assertEquals(1, rows.size());
        OjRating row = rows.get(0);
        // d1:10*15=150 ; d7:10*490=4900 → P=5050 ; C=5*(1500-1200)=1500 → total=6550
        assertEquals(5050.0, row.getProblemScore(), 0.01);
        assertEquals(1500.0, row.getContestScore(), 0.01);
        assertEquals(6550.0, row.getTotalScore(), 0.01);
        assertEquals(6550L, row.getDisplayValue());
        assertEquals(20, row.getWindowProblemCount());
    }

    @Test
    void 线性缩放0点1兼容() throws Exception {
        OjRatingMapper mapper = mock(OjRatingMapper.class);
        OjRatingSettings settings = mock(OjRatingSettings.class);
        when(settings.load()).thenReturn(cfg("linear", 0.1, false, false));
        when(mapper.firstAcByDifficulty(anyInt())).thenReturn(List.of(fa(1, 7, 10)));
        when(mapper.allRatings()).thenReturn(List.of());

        OjRatingService svc = serviceWith(mapper, settings, mock(UserMapper.class), new ObjectMapper());
        svc.recompute();

        OjRating row = captureInserted(mapper).get(0);
        assertEquals(4900.0, row.getTotalScore(), 0.01);
        assertEquals(490L, row.getDisplayValue());
    }

    // ---------------- 曲线展示（默认） ----------------

    @Test
    void 曲线模式展示值不超一千且随分递增() throws Exception {
        OjRatingMapper mapper = mock(OjRatingMapper.class);
        OjRatingSettings settings = mock(OjRatingSettings.class);
        when(settings.load()).thenReturn(cfg("curve", 1.0, false, false));
        // 用户 1：10 道 d7 = 4900；用户 2：每难度 60 道 1~9 → 极大分
        List<FirstAcDifficultyRow> rows = new ArrayList<>();
        rows.add(fa(1, 7, 10));
        for (int d = 1; d <= 9; d++) {
            rows.add(fa(2, d, 60));
        }
        when(mapper.firstAcByDifficulty(anyInt())).thenReturn(rows);
        when(mapper.allRatings()).thenReturn(List.of());

        OjRatingService svc = serviceWith(mapper, settings, mock(UserMapper.class), new ObjectMapper());
        svc.recompute();

        Map<Long, OjRating> byUser = new HashMap<>();
        for (OjRating r : captureInserted(mapper)) {
            byUser.put(r.getUserId(), r);
        }
        long d1 = byUser.get(1L).getDisplayValue();
        long d2 = byUser.get(2L).getDisplayValue();
        // 展示值都在 0~1000，且分高者展示值不低
        assertTrue(d1 >= 0 && d1 <= 1000, "用户1 展示值越界: " + d1);
        assertTrue(d2 >= 0 && d2 <= 1000, "用户2 展示值越界: " + d2);
        assertTrue(d2 >= d1, "总分更高者展示值应不低于低者");
        assertEquals(1000L, d2, "极大总分应触顶 1000（不超）");
    }

    // ---------------- 各分项：行为分 / 违规扣分 ----------------

    @Test
    void 行为分与违规扣分进入总分() throws Exception {
        OjRatingMapper mapper = mock(OjRatingMapper.class);
        OjRatingSettings settings = mock(OjRatingSettings.class);
        when(settings.load()).thenReturn(cfg("curve", 1.0, true, true));
        when(mapper.firstAcByDifficulty(anyInt())).thenReturn(List.of(fa(1, 7, 10)));
        when(mapper.allRatings()).thenReturn(List.of());
        UserIdCountRow ad = new UserIdCountRow();
        ad.setUserId(1L);
        ad.setCnt(50L);
        when(mapper.activeDays(anyInt())).thenReturn(List.of(ad));
        ViolationEventRow hit = new ViolationEventRow();
        hit.setUserId(1L);
        hit.setSource("text");
        hit.setCreatedAt(OffsetDateTime.now());
        when(mapper.sensitiveHits(null)).thenReturn(List.of(hit));
        when(mapper.mutes(null)).thenReturn(List.of());
        when(mapper.resolvedReports(null)).thenReturn(List.of());

        OjRatingService svc = serviceWith(mapper, settings, mock(UserMapper.class), new ObjectMapper());
        svc.recompute();

        OjRating row = captureInserted(mapper).get(0);
        // P=4900 ; B=5*50=250 ; V=20(当月不衰减) → total=4900+250-20=5130
        assertEquals(250.0, row.getBehaviorScore(), 0.01);
        assertEquals(20.0, row.getViolationScore(), 0.01);
        assertEquals(5130.0, row.getTotalScore(), 0.01);
        // 展示值曲线映射：5130 → 约 976（黑档），恒不超 1000
        assertTrue(row.getDisplayValue() > 0 && row.getDisplayValue() <= 1000);
    }

    @Test
    void 违规扣分扣不到负分() throws Exception {
        OjRatingMapper mapper = mock(OjRatingMapper.class);
        OjRatingSettings settings = mock(OjRatingSettings.class);
        when(settings.load()).thenReturn(cfg("curve", 1.0, false, true));
        when(mapper.firstAcByDifficulty(anyInt())).thenReturn(List.of());
        when(mapper.allRatings()).thenReturn(List.of());
        List<ViolationEventRow> hits = new ArrayList<>();
        for (int i = 0; i < 100; i++) {
            ViolationEventRow h = new ViolationEventRow();
            h.setUserId(9L);
            h.setSource("text");
            h.setCreatedAt(OffsetDateTime.now());
            hits.add(h);
        }
        when(mapper.sensitiveHits(null)).thenReturn(hits);
        when(mapper.mutes(null)).thenReturn(List.of());
        when(mapper.resolvedReports(null)).thenReturn(List.of());

        OjRatingService svc = serviceWith(mapper, settings, mock(UserMapper.class), new ObjectMapper());
        svc.recompute();

        OjRating row = captureInserted(mapper).get(0);
        assertEquals(0.0, row.getTotalScore(), 1e-9);
        assertEquals(0L, row.getDisplayValue());
    }

    // ---------------- 窗口内去重口径由 Mapper 保证；此处校验透传 ----------------

    @Test
    void 未评定难度按d1权重计入() throws Exception {
        OjRatingMapper mapper = mock(OjRatingMapper.class);
        OjRatingSettings settings = mock(OjRatingSettings.class);
        when(settings.load()).thenReturn(cfg("curve", 1.0, false, false));
        when(mapper.firstAcByDifficulty(anyInt())).thenReturn(List.of(fa(1, null, 10)));
        when(mapper.allRatings()).thenReturn(List.of());

        OjRatingService svc = serviceWith(mapper, settings, mock(UserMapper.class), new ObjectMapper());
        svc.recompute();

        OjRating row = captureInserted(mapper).get(0);
        assertEquals(150.0, row.getProblemScore(), 0.01); // 10 * W(null)=15
    }

    // ---------------- 明细 ----------------

    @Test
    void 明细解析与字段() {
        OjRatingMapper mapper = mock(OjRatingMapper.class);
        OjRatingSettings settings = mock(OjRatingSettings.class);
        when(settings.load()).thenReturn(cfg("curve", 1.0, false, false));

        OjRating row = new OjRating();
        row.setUserId(7L);
        row.setProblemScore(5050d);
        row.setContestScore(1500d);
        row.setBehaviorScore(0d);
        row.setViolationScore(0d);
        row.setTotalScore(6550d);
        row.setDisplayValue(6550L);
        row.setWindowProblemCount(20);
        row.setActiveDays(3);
        row.setContestRating(1500);
        row.setComputedAt(OffsetDateTime.now());
        row.setDetailJson("[{\"difficulty\":1,\"count\":10,\"weight\":15.0,\"threshold\":40,\"score\":150.0}]");
        when(mapper.selectById(7L)).thenReturn(row);

        User u = new User();
        u.setId(7L);
        u.setUsername("student");
        UserMapper um = mock(UserMapper.class);
        when(um.selectById(7L)).thenReturn(u);

        OjRatingService svc = serviceWith(mapper, settings, um, new ObjectMapper());
        OjRatingDetailVO vo = svc.detail(7L);
        assertEquals(6550.0, vo.getTotalScore(), 0.01);
        assertEquals(6550L, vo.getDisplayValue());
        assertEquals(1, vo.getDifficulties().size());
        assertEquals(10, vo.getDifficulties().get(0).getCount());
        // 展示值 6550 超出默认分档上限 → 归最后一档 black
        assertEquals("black", vo.getTier());
    }

    // ---------------- 榜单 ----------------

    @Test
    void 榜单按序编号并裁剪真名_含分档() {
        OjRatingMapper mapper = mock(OjRatingMapper.class);
        OjRatingSettings settings = mock(OjRatingSettings.class);
        when(settings.load()).thenReturn(cfg("curve", 1.0, false, false));
        when(mapper.selectCount(any())).thenReturn(2L);
        when(mapper.topRating(anyInt(), anyInt(), any()))
                .thenReturn(List.of(rating(1, "a", 100, 626, 5), rating(2, "b", 50, 96, 3)));

        OjRatingService svc = serviceWith(mapper, settings, mock(UserMapper.class), new ObjectMapper());
        var list = svc.ranking(50, null);
        assertEquals(2, list.size());
        assertEquals(1, list.get(0).getRank());
        assertEquals(2, list.get(1).getRank());
        assertEquals(626L, list.get(0).getValue());
        assertEquals("blue", list.get(0).getTier());
        assertEquals("red", list.get(1).getTier());
    }

    @Test
    void 积分功能关闭时榜单为空() {
        OjRatingMapper mapper = mock(OjRatingMapper.class);
        OjRatingSettings settings = mock(OjRatingSettings.class);
        OjRatingSettings.Cfg offCfg = new OjRatingSettings.Cfg(false, 365, 8d, 1.8d, Map.of(), 25, Map.of(), 40,
                1.0d, 15d, true, 5d, 1200, false, 5d, 100, false, Map.of(), 0.9d, 1.0, 0,
                "curve", 1000d, 3000d, 0.95d, 2.0d, 65d, 230d, 9999d,
                "fixed", tiers(), percentileTiers(), "0 3 * * *", "n");
        when(settings.load()).thenReturn(offCfg);
        OjRatingService svc = serviceWith(mapper, settings, mock(UserMapper.class), new ObjectMapper());
        assertTrue(svc.ranking(50, null).isEmpty());
        assertFalse(svc.detail(1L).getEnabled());
    }
}
