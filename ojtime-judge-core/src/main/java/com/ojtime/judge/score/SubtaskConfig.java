package com.ojtime.judge.score;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 子任务（subtask）配置：对标 HydroOJ 的 {@code subtasks}（阶段66）。
 *
 * <p>一个子任务把若干测试点归为一组，并给出该组的<b>总分</b>与<b>组内计分方式</b>：</p>
 * <ul>
 *   <li>{@code id}：子任务标识（同题内唯一，用于 {@link #dependsOn} 引用）。</li>
 *   <li>{@code score}：该子任务满分。</li>
 *   <li>{@code type}：{@code sum}=组内各点得分之和 / {@code min}=组内最低点得分 /
 *       {@code max}=组内最高点得分；未知值按 {@code sum} 处理。</li>
 *   <li>{@code dependsOn}（JSON 字段名 {@code if}）：前置子任务 id 列表——
 *       仅当这些前置子任务<b>全部满分</b>时本子任务才计分，否则得 0。</li>
 *   <li>{@code cases}：本组包含的测试点序号（1 起，与 {@code N.in} 的 N 对应）。</li>
 * </ul>
 *
 * <p>本类纯 Java、零依赖，供判题内核（{@link SubtaskScorer}）与 web 侧共用。</p>
 */
public class SubtaskConfig {

    public static final String TYPE_SUM = "sum";
    public static final String TYPE_MIN = "min";
    public static final String TYPE_MAX = "max";

    private String id;

    private int score;

    private String type = TYPE_SUM;

    /** 前置子任务 id（全部满分才计分）；JSON 序列化名见 web 侧 {@code SubtaskVO} 的 {@code if}。 */
    private List<String> dependsOn = new ArrayList<>();

    /** 本组测试点序号（1 起）。 */
    private List<Integer> cases = new ArrayList<>();

    public SubtaskConfig() {
    }

    public SubtaskConfig(String id, int score, String type, List<String> dependsOn, List<Integer> cases) {
        this.id = id;
        this.score = score;
        this.type = normalizeType(type);
        this.dependsOn = dependsOn == null ? new ArrayList<>() : new ArrayList<>(dependsOn);
        this.cases = cases == null ? new ArrayList<>() : new ArrayList<>(cases);
    }

    /** 归一化组内计分方式：未知/空按 {@code sum}。 */
    public static String normalizeType(String raw) {
        if (raw == null) {
            return TYPE_SUM;
        }
        String t = raw.trim().toLowerCase(Locale.ROOT);
        if (TYPE_MIN.equals(t)) {
            return TYPE_MIN;
        }
        if (TYPE_MAX.equals(t)) {
            return TYPE_MAX;
        }
        return TYPE_SUM;
    }

    /** 是否为合法的组内计分方式（sum/min/max）；用于保存前校验。 */
    public static boolean isValidType(String raw) {
        if (raw == null) {
            return false;
        }
        String t = raw.trim().toLowerCase(Locale.ROOT);
        return TYPE_SUM.equals(t) || TYPE_MIN.equals(t) || TYPE_MAX.equals(t);
    }

    /** 前置依赖（永不返回 null）。 */
    public List<String> dependencies() {
        return dependsOn == null ? List.of() : dependsOn;
    }

    /** 本组测试点序号（永不返回 null）。 */
    public List<Integer> caseIndices() {
        return cases == null ? List.of() : cases;
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public int getScore() {
        return score;
    }

    public void setScore(int score) {
        this.score = score;
    }

    public String getType() {
        return type == null ? TYPE_SUM : type;
    }

    public void setType(String type) {
        this.type = normalizeType(type);
    }

    public List<String> getDependsOn() {
        return dependsOn;
    }

    public void setDependsOn(List<String> dependsOn) {
        this.dependsOn = dependsOn == null ? new ArrayList<>() : new ArrayList<>(dependsOn);
    }

    public List<Integer> getCases() {
        return cases;
    }

    public void setCases(List<Integer> cases) {
        this.cases = cases == null ? new ArrayList<>() : new ArrayList<>(cases);
    }
}
