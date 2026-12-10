package com.ojtime.web.ranking;

import com.ojtime.web.auth.perm.RealnameMasker;
import com.ojtime.web.ranking.dto.RankingEntryVO;
import com.ojtime.web.ranking.dto.RankingRow;
import com.ojtime.web.ranking.mapper.RankingMapper;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * 排行榜服务：三榜（AC / 活跃 / 哇点）聚合 + 名次编号。
 *
 * <p>公开只读，无权限校验。type 非法抛 {@link IllegalArgumentException}（→400）。</p>
 */
@Service("globalRankingService")
public class RankingService {

    public static final String TYPE_AC = "ac";
    public static final String TYPE_ACTIVE = "active";
    public static final String TYPE_COIN = "coin";

    private static final int MAX_LIMIT = 100;

    private final RankingMapper rankingMapper;

    private final RealnameMasker realnameMasker;

    public RankingService(
                      RealnameMasker realnameMasker,
                  RankingMapper rankingMapper) {

        this.realnameMasker = realnameMasker;
        this.rankingMapper = rankingMapper;
    }

    /** 取某一类榜单前 limit 名（全站榜；等价于 {@code ranking(type, limit, null)}）。 */
    public List<RankingEntryVO> ranking(String type, int limit) {
        return ranking(type, limit, null);
    }

    /** 单页上限（分页时也生效，防止一次拉太多）。 */
    public static int maxLimit() {
        return MAX_LIMIT;
    }

    /**
     * 取某一类榜单前 limit 名；可选按班级筛选。
     *
     * <p>{@code clazzId} 为空（或 &le; 0）→ 全站榜，行为与引入该参数前<b>完全一致</b>（回归安全）。</p>
     * <p>{@code clazzId} 非空 → 只统计该班级成员，并<b>在班内重新排名</b>：
     * 名次在下方组装 VO 时按返回顺序从 1 连续编号，因此天然得到「班内名次」而非全站名次。</p>
     */
    public List<RankingEntryVO> ranking(String type, int limit, Long clazzId) {
        return ranking(type, limit, 0, clazzId);
    }

    /**
     * 分页版：取榜单第 {@code offset+1} 名起的 {@code limit} 条（名次按 offset 连续编号）。
     *
     * @param offset 偏移量（&le;0 视为 0）
     */
    public List<RankingEntryVO> ranking(String type, int limit, int offset, Long clazzId) {
        String t = type == null ? TYPE_AC : type.trim().toLowerCase();
        int n = Math.min(Math.max(1, limit), MAX_LIMIT);
        int off = Math.max(0, offset);
        // clazzId <= 0 视为「不筛选」（全站），避免前端传 0 / 负值导致空榜
        Long filterClazzId = (clazzId == null || clazzId <= 0L) ? null : clazzId;

        List<RankingRow> rows = switch (t) {
            case TYPE_AC -> rankingMapper.topAc(n, off, filterClazzId);
            case TYPE_ACTIVE -> rankingMapper.topActive(n, off, filterClazzId);
            case TYPE_COIN -> rankingMapper.topCoin(n, off, filterClazzId);
            default -> throw new IllegalArgumentException("不支持的榜单类型: " + type);
        };

        List<RankingEntryVO> out = new ArrayList<>(rows.size());
        int rank = off + 1;
        for (RankingRow row : rows) {
            RankingEntryVO vo = new RankingEntryVO();
            vo.setRank(rank++);
            vo.setUserId(row.getUserId());
            vo.setUsername(row.getUsername());
            // 阶段55：非 staff / 匿名查看者看不到他人真名（本人恒可见）
            vo.setRealname(realnameMasker.mask(row.getRealname(), row.getUserId()));
            vo.setValue(row.getValue());
            out.add(vo);
        }
        return out;
    }
}
