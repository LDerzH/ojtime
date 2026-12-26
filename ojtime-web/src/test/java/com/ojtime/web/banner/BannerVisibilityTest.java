package com.ojtime.web.banner;

import com.ojtime.web.banner.entity.Banner;
import com.ojtime.web.banner.mapper.BannerMapper;
import com.ojtime.web.clazz.CampusScope;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 横幅时间窗可见性测试（阶段63）。
 *
 * <p>覆盖 {@link Banner#visibleAt} 的全部边界：未启用、无时间窗、未开始、已结束、
 * 区间内，以及 start/end 单侧为空的四种组合与闭区间端点。</p>
 */
class BannerVisibilityTest {

    private static OffsetDateTime at(int day, int hour) {
        return OffsetDateTime.of(2026, 9, day, hour, 0, 0, 0, ZoneOffset.ofHours(8));
    }

    private static Banner banner(boolean enabled, OffsetDateTime startAt, OffsetDateTime endAt) {
        Banner b = new Banner();
        b.setEnabled(enabled);
        b.setStartAt(startAt);
        b.setEndAt(endAt);
        return b;
    }

    @Test
    void viewerWithoutCampusOnlySeesSchoolWideBanners() {
        BannerMapper mapper = mock(BannerMapper.class);
        Banner global = banner(true, null, null);
        global.setId(1L);
        Banner campus = banner(true, null, null);
        campus.setId(2L);
        campus.setCampusId(10L);
        when(mapper.selectList(any())).thenReturn(List.of(global, campus));

        var visible = new BannerService(mapper, mock(CampusScope.class)).listEnabled();

        assertEquals(1, visible.size());
        assertEquals(1L, visible.getFirst().getId());
    }

    /** 边界1：enabled=false → 永不显示，与时间窗无关。 */
    @Test
    void disabledNeverVisible() {
        OffsetDateTime now = at(24, 12);
        assertFalse(Banner.visibleAt(banner(false, null, null), now));
        assertFalse(Banner.visibleAt(banner(false, at(24, 8), at(24, 20)), now));
    }

    /** 边界2：startAt / endAt 均为空 → 不限开始、不限结束（启用即显示）。 */
    @Test
    void bothNullMeansAlwaysVisibleWhenEnabled() {
        assertTrue(Banner.visibleAt(banner(true, null, null), at(24, 12)));
    }

    /** 边界3：当前时间 < startAt → 不显示；恰好等于 startAt → 显示（闭区间）。 */
    @Test
    void beforeStartInvisible_atStartVisible() {
        OffsetDateTime start = at(24, 10);
        assertFalse(Banner.visibleAt(banner(true, start, null), at(24, 9)));
        assertTrue(Banner.visibleAt(banner(true, start, null), start));
        assertTrue(Banner.visibleAt(banner(true, start, null), at(24, 11)));
    }

    /** 边界4：当前时间 > endAt → 不显示；恰好等于 endAt → 显示（闭区间）。 */
    @Test
    void afterEndInvisible_atEndVisible() {
        OffsetDateTime end = at(24, 20);
        assertFalse(Banner.visibleAt(banner(true, null, end), at(24, 21)));
        assertTrue(Banner.visibleAt(banner(true, null, end), end));
        assertTrue(Banner.visibleAt(banner(true, null, end), at(24, 19)));
    }

    /** 区间内可见；单侧为空分别表示该侧不限。 */
    @Test
    void insideWindowVisible() {
        Banner b = banner(true, at(24, 8), at(24, 20));
        assertTrue(Banner.visibleAt(b, at(24, 12)));
        assertTrue(Banner.visibleAt(b, at(24, 8)));
        assertTrue(Banner.visibleAt(b, at(24, 20)));
        // 单侧为空
        assertTrue(Banner.visibleAt(banner(true, at(24, 8), null), at(30, 0)));
        assertTrue(Banner.visibleAt(banner(true, null, at(24, 20)), at(23, 0)));
    }

    /** 区间外（早于开始 / 晚于结束）不可见。 */
    @Test
    void outsideWindowInvisible() {
        Banner b = banner(true, at(24, 8), at(24, 20));
        assertFalse(Banner.visibleAt(b, at(24, 7)));
        assertFalse(Banner.visibleAt(b, at(24, 21)));
        assertFalse(Banner.visibleAt(b, at(25, 0)));
    }
}
