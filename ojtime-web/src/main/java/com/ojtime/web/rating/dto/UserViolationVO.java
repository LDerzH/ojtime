package com.ojtime.web.rating.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 单用户违规当前扣分聚合 VO（信息架构重构 B 批，只读）。
 *
 * <p>每条事件给出原始单价与按现行参数衰减后的当前扣分，{@code totalCurrentPenalty}
 * 为当前扣分合计（口径与全量重算 computeViolations 一致；反 AI 违规不纳入）。</p>
 */
@Data
public class UserViolationVO {
    private Long userId;
    /** 各违规事件（按发生时间倒序） */
    private List<UserViolationItemVO> items = new ArrayList<>();
    /** 当前扣分合计（衰减后） */
    private Double totalCurrentPenalty = 0d;
}
