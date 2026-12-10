package com.ojtime.web.problem.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 子任务分组配置 VO（阶段66），对标 HydroOJ 的 {@code subtasks}。
 *
 * <p>字段：{@code id}（同题内唯一）、{@code score}（子任务满分）、
 * {@code type}（{@code sum}/{@code min}/{@code max}）、{@code if}（前置子任务 id 列表，
 * 全部满分才计分；JSON 键名固定为 {@code if}）、{@code cases}（本组测试点序号，1 起）。</p>
 */
@Data
public class SubtaskVO {

    private String id;

    private Integer score;

    /** 组内计分方式：sum / min / max */
    private String type;

    /** 前置子任务 id 列表（全部满分才计分）；JSON 字段名固定为 {@code if} */
    @JsonProperty("if")
    private List<String> dependsOn = new ArrayList<>();

    /** 本组测试点序号（1 起） */
    private List<Integer> cases = new ArrayList<>();
}
