package com.ojtime.web.contest.dto;

import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 比赛横幅轮播项 VO（比赛列表页顶部 / 首页轮播区）。
 *
 * <p>仅包含未开始（upcoming）与进行中（running）的公开比赛，
 * 进行中排前面，其余按开始时间升序。</p>
 */
@Data
public class ContestBannerVO {

    private Long id;

    private String title;

    private OffsetDateTime beginAt;

    private OffsetDateTime endAt;

    /** upcoming / running */
    private String status;

    /** 自定义横幅图片 URL（可空 → 前端生成默认样式） */
    private String bannerUrl;

    /** 首页轮播专用横幅（可空 → 首页沿用 bannerUrl） */
    private String homeBannerUrl;

    /** 赛制：ACM / OI / IOI / LEDO */
    private String rule;

    private Integer problemCount;
}
