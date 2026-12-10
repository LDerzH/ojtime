package com.ojtime.web.problem.dto;

import lombok.Data;

import java.util.List;

/**
 * 设置题目「子任务分组」的请求体（阶段66）。
 *
 * <p>{@code subtasks} 为子任务数组；传入 null / 空数组表示清空子任务配置，
 * 判题回退到阶段62 的「按测试点给分」默认规则（按总分平均分配、余数给后点）。</p>
 */
@Data
public class SubtaskConfigRequest {

    private List<SubtaskVO> subtasks;
}
