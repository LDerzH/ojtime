package com.ojtime.web.ranking;

import com.ojtime.web.auth.perm.RealnameMasker;
import com.ojtime.web.ranking.dto.RankingEntryVO;
import com.ojtime.web.ranking.dto.RankingRow;
import com.ojtime.web.ranking.mapper.RankingMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

/**
 * {@link RankingService} 关键路径测试（Mockito）。
 *
 * <p>覆盖：三榜路由、班级筛选参数透传、班内重新排名、无 clazzId 回归等价、limit 裁剪、非法 type。</p>
 */
class RankingServiceTest {

    private RankingMapper rankingMapper;
    private RankingService service;

    @BeforeEach
    void setUp() {
        rankingMapper = mock(RankingMapper.class);
        RealnameMasker realnameMasker = mock(RealnameMasker.class);
        when(realnameMasker.mask(anyString(), anyLong())).thenAnswer(inv -> inv.getArgument(0));
        service = new RankingService(realnameMasker, rankingMapper);
    }

    private static RankingRow row(long id, String username, long value) {
        RankingRow r = new RankingRow();
        r.setUserId(id);
        r.setUsername(username);
        r.setRealname(username + "-real");
        r.setValue(value);
        return r;
    }

    // ------------------------------------------------------------------
    // 无 clazzId：全站榜，与原逻辑等价
    // ------------------------------------------------------------------

    @Test
    void 全站AC榜_不传clazzId_透传null_保持mapper顺序与名次() {
        when(rankingMapper.topAc(50, 0, null))
                .thenReturn(List.of(row(3, "c", 9), row(1, "a", 7), row(2, "b", 5)));

        List<RankingEntryVO> out = service.ranking("ac", 50);

        assertEquals(3, out.size());
        // 名次 1 起、连续，且顺序严格沿用 mapper 返回顺序（不重排）
        assertEquals(1, out.get(0).getRank());
        assertEquals(2, out.get(1).getRank());
        assertEquals(3, out.get(2).getRank());
        assertEquals(3L, out.get(0).getUserId());
        assertEquals(1L, out.get(1).getUserId());
        assertEquals(2L, out.get(2).getUserId());
        assertEquals(9L, out.get(0).getValue());
        assertEquals(5L, out.get(2).getValue());
        verify(rankingMapper).topAc(50, 0, null);
        verifyNoMoreInteractions(rankingMapper);
    }

    @Test
    void 全站榜_两参重载等价于clazzId为null() {
        when(rankingMapper.topCoin(10, 0, null)).thenReturn(List.of(row(1, "a", 100)));

        List<RankingEntryVO> out = service.ranking("coin", 10);

        assertEquals(1, out.size());
        assertEquals(100L, out.get(0).getValue());
        assertEquals(1, out.get(0).getRank());
        verify(rankingMapper).topCoin(10, 0, null);
    }

    @Test
    void clazzId为0或负数_视为全站不筛选() {
        when(rankingMapper.topActive(20, 0, null)).thenReturn(List.of(row(1, "a", 4)));

        service.ranking("active", 20, 0L);
        service.ranking("active", 20, -5L);

        verify(rankingMapper, times(2)).topActive(20, 0, null);
    }

    // ------------------------------------------------------------------
    // 传 clazzId：班内榜 + 重新排名
    // ------------------------------------------------------------------

    @Test
    void 传clazzId_AC榜_透传班级id_班内名次重新从1开始() {
        // 班内只有 3 个人；名次应为 1/2/3（而非其全站名次）
        when(rankingMapper.topAc(50, 0, 7L))
                .thenReturn(List.of(row(20, "x", 30), row(11, "y", 25), row(35, "z", 1)));

        List<RankingEntryVO> out = service.ranking("ac", 50, 7L);

        assertEquals(3, out.size());
        assertEquals(1, out.get(0).getRank());
        assertEquals(2, out.get(1).getRank());
        assertEquals(3, out.get(2).getRank());
        assertEquals(20L, out.get(0).getUserId());
        assertEquals(11L, out.get(1).getUserId());
        assertEquals(35L, out.get(2).getUserId());
        verify(rankingMapper).topAc(50, 0, 7L);
        verifyNoMoreInteractions(rankingMapper);
    }

    @Test
    void 传clazzId_活跃榜_透传班级id() {
        when(rankingMapper.topActive(10, 0, 7L)).thenReturn(List.of(row(2, "b", 3)));
        service.ranking("active", 10, 7L);
        verify(rankingMapper).topActive(10, 0, 7L);
    }

    @Test
    void 传clazzId_金币榜_透传班级id() {
        when(rankingMapper.topCoin(10, 0, 7L)).thenReturn(List.of(row(2, "b", 3)));
        service.ranking("coin", 10, 7L);
        verify(rankingMapper).topCoin(10, 0, 7L);
    }

    @Test
    void 空班级_返回空榜不报错() {
        when(rankingMapper.topAc(50, 0, 999L)).thenReturn(List.of());

        List<RankingEntryVO> out = service.ranking("ac", 50, 999L);

        assertEquals(0, out.size());
        verify(rankingMapper).topAc(50, 0, 999L);
    }

    // ------------------------------------------------------------------
    // 其它
    // ------------------------------------------------------------------

    @Test
    void 非法type_抛IllegalArgumentException_不查库() {
        assertThrows(IllegalArgumentException.class, () -> service.ranking("nope", 10, null));
        assertThrows(IllegalArgumentException.class, () -> service.ranking("nope", 10, 5L));
        verify(rankingMapper, never()).topAc(anyInt(), anyInt(), any());
    }

    @Test
    void limit裁剪_下限1上限100() {
        when(rankingMapper.topAc(1, 0, null)).thenReturn(List.of());
        when(rankingMapper.topAc(100, 0, null)).thenReturn(List.of());

        service.ranking("ac", 0);
        service.ranking("ac", 9999);

        verify(rankingMapper).topAc(1, 0, null);
        verify(rankingMapper).topAc(100, 0, null);
    }

    @Test
    void type大小写与空白容错_null默认为ac() {
        when(rankingMapper.topAc(5, 0, 3L)).thenReturn(List.of());
        service.ranking("  AC ", 5, 3L);
        service.ranking(null, 5, 3L);
        verify(rankingMapper, times(2)).topAc(5, 0, 3L);
    }
}
