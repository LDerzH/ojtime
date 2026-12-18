package com.ojtime.web.contest.dto;

import com.ojtime.web.clazz.ClazzGroupService.Group;
import lombok.Data;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 榜单 VO：名次 + 每题状态/得分/罚时 + 总分。
 */
@Data
public class RankingVO {

    private Long contestId;

    private boolean canViewAnalysis;

    /** contest | homework（作业前端据此隐藏赛制/罚时/封榜） */
    private String kind;

    private String rule;

    /**
     * 是否封榜中：为 true 时榜单处于封榜状态。
     * <ul>
     *   <li>若 {@link #freezeAt} 非空：榜单为「封榜时刻的快照」（只统计封榜时间点之前的提交），
     *       {@code rows}/{@code problems} 正常返回，比赛结束后自动解封显示最终榜单。</li>
     *   <li>若 {@link #freezeAt} 为空（兼容阶段56 的 OI 整榜隐藏）：{@code rows}/{@code problems} 为空，
     *       待比赛结束后揭晓。</li>
     * </ul>
     */
    private boolean frozen = false;

    /** 封榜时刻（快照口径）；为空表示非「快照式封榜」。 */
    private String freezeAt;

    /** 解封时刻（= 比赛结束时间）；为空表示未知。 */
    private String unfreezeAt;

    /** 榜单计算时间 */
    private String generatedAt;

    /** 题目表头（顺序与行内 problems 对齐） */
    private List<RankingProblemVO> problems = new ArrayList<>();

    public record ClassOption(Long id, String name) {}

    private List<ClassOption> clazzOptions = List.of();

    private Map<Long, List<Group>> clazzGroups = Map.of();

    private List<RankingRowVO> rows = new ArrayList<>();
}
