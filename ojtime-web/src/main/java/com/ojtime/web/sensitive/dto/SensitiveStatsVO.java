package com.ojtime.web.sensitive.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 敏感词命中统计（阶段「敏感词过滤 + 自动禁言」追加；误杀监控）。
 *
 * <p>窗口由 {@code days} 指定（默认 7 天）。</p>
 */
@Data
public class SensitiveStatsVO {

    /** 统计窗口天数 */
    private int days;

    /** 窗口内命中总数 */
    private long totalHits;

    /** 命中 Top 词 */
    private List<WordCount> topWords = new ArrayList<>();

    /** 命中 Top 用户 */
    private List<UserCount> topUsers = new ArrayList<>();

    /** 近 N 天按天趋势 */
    private List<DayCount> daily = new ArrayList<>();

    /** 按级别分布（1/2/3） */
    private List<LevelCount> levels = new ArrayList<>();

    @Data
    public static class WordCount {
        private String word;
        private long count;
    }

    @Data
    public static class UserCount {
        private Long userId;
        private String username;
        private long count;
    }

    @Data
    public static class DayCount {
        private String day;
        private long count;
    }

    @Data
    public static class LevelCount {
        private Integer level;
        private long count;
    }
}
