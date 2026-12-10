package com.ojtime.web.problem;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ojtime.judge.score.SubtaskConfig;
import com.ojtime.judge.score.SubtaskScorer;
import com.ojtime.web.problem.dto.SubtaskVO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 子任务分组配置的「校验 / 归一化 / 序列化 / 反序列化」（阶段66）。
 *
 * <p>web 侧负责把 {@link SubtaskVO}（JSON 友好，字段名 {@code if}）与判题内核的
 * {@link SubtaskConfig} 互转，并在保存前做完整校验（非法给 400）。</p>
 *
 * <p>存储：{@code problem_data.subtask_config}（text，JSON 数组）；null / 空 = 未配置，
 * 判题回退到阶段62 的「按测试点给分」默认逻辑（见 {@code CaseScoreAllocator}）。</p>
 */
public final class SubtaskSupport {

    private static final Logger log = LoggerFactory.getLogger(SubtaskSupport.class);

    private static final ObjectMapper OM = new ObjectMapper();

    private SubtaskSupport() {
    }

    /**
     * 解析存储的 {@code subtask_config} JSON 为判题内核配置。
     *
     * <p>null / 空 / 非法 / 空数组 → 空列表（表示未配置，调用方回退默认逻辑），
     * 绝不抛异常影响判题主流程。</p>
     */
    public static List<SubtaskConfig> parseConfig(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            List<SubtaskVO> vos = OM.readValue(json, new TypeReference<List<SubtaskVO>>() {
            });
            if (vos == null || vos.isEmpty()) {
                return List.of();
            }
            return toConfigs(vos);
        } catch (Exception e) {
            log.warn("subtask_config 解析失败，按未配置处理: {}", json, e);
            return List.of();
        }
    }

    /**
     * 解析存储的 {@code subtask_config} JSON 为展示用 {@link SubtaskVO} 列表。
     * null / 空 / 非法 → 空列表。
     */
    public static List<SubtaskVO> parseVos(String json) {
        if (json == null || json.isBlank()) {
            return new ArrayList<>();
        }
        try {
            List<SubtaskVO> vos = OM.readValue(json, new TypeReference<List<SubtaskVO>>() {
            });
            return vos == null ? new ArrayList<>() : vos;
        } catch (Exception e) {
            log.warn("subtask_config 解析失败，按空处理: {}", json);
            return new ArrayList<>();
        }
    }

    /** {@link SubtaskVO} → 内核 {@link SubtaskConfig}（宽松：非法字段按默认处理）。 */
    public static List<SubtaskConfig> toConfigs(List<SubtaskVO> vos) {
        if (vos == null || vos.isEmpty()) {
            return List.of();
        }
        List<SubtaskConfig> out = new ArrayList<>(vos.size());
        for (SubtaskVO vo : vos) {
            if (vo == null) {
                continue;
            }
            out.add(new SubtaskConfig(
                    vo.getId(),
                    vo.getScore() == null ? 0 : vo.getScore(),
                    vo.getType(),
                    vo.getDependsOn(),
                    vo.getCases()));
        }
        return out;
    }

    /** 序列化子任务列表为存储用 JSON；空列表 → null（表示未配置）。 */
    public static String toJson(List<SubtaskVO> vos) {
        if (vos == null || vos.isEmpty()) {
            return null;
        }
        try {
            return OM.writeValueAsString(vos);
        } catch (Exception e) {
            throw new IllegalStateException("序列化子任务配置失败: " + e.getMessage(), e);
        }
    }

    /**
     * 保存前校验并归一化子任务配置。
     *
     * <p>规则：</p>
     * <ul>
     *   <li>空列表 / null → 返回空列表（表示清空配置）。</li>
     *   <li>{@code id} 非空、同题内唯一。</li>
     *   <li>{@code score} 非负整数（null 视为 0）。</li>
     *   <li>{@code type} 为 sum/min/max（空 → sum）。</li>
     *   <li>{@code cases} 每项为正整数；已上传测试数据时须 &le; 测试点数；
     *       同一测试点不得出现在多个子任务中（不重复分组）。</li>
     *   <li>{@code if} 依赖须引用存在的子任务 id、不得自依赖、不得成环。</li>
     * </ul>
     *
     * @param subtasks  待校验配置
     * @param caseCount 当前测试点数（&le;0 表示暂无数据，跳过上界校验）
     * @return 归一化后的配置（id/type/deps 已 trim，cases 保留原顺序）
     * @throws IllegalArgumentException 任一规则不满足
     */
    public static List<SubtaskVO> validate(List<SubtaskVO> subtasks, int caseCount) {
        if (subtasks == null || subtasks.isEmpty()) {
            return new ArrayList<>();
        }
        List<SubtaskVO> normalized = new ArrayList<>(subtasks.size());
        Set<String> ids = new LinkedHashSet<>();
        Set<Integer> usedCases = new HashSet<>();
        for (int i = 0; i < subtasks.size(); i++) {
            SubtaskVO src = subtasks.get(i);
            int no = i + 1;
            if (src == null) {
                throw new IllegalArgumentException("第 " + no + " 个子任务为空");
            }
            String id = src.getId() == null ? "" : src.getId().trim();
            if (id.isEmpty()) {
                throw new IllegalArgumentException("第 " + no + " 个子任务缺少 id");
            }
            if (!ids.add(id)) {
                throw new IllegalArgumentException("子任务 id 重复: " + id);
            }

            int score = src.getScore() == null ? 0 : src.getScore();
            if (score < 0) {
                throw new IllegalArgumentException("子任务 " + id + " 的 score 不能为负");
            }

            String rawType = src.getType();
            String type;
            if (rawType == null || rawType.isBlank()) {
                type = SubtaskConfig.TYPE_SUM;
            } else if (SubtaskConfig.isValidType(rawType)) {
                type = rawType.trim().toLowerCase(Locale.ROOT);
            } else {
                throw new IllegalArgumentException("子任务 " + id + " 的 type 非法（须为 sum/min/max）: " + rawType);
            }

            List<Integer> cases = new ArrayList<>();
            Set<Integer> seenLocal = new HashSet<>();
            if (src.getCases() != null) {
                for (Integer c : src.getCases()) {
                    if (c == null || c <= 0) {
                        throw new IllegalArgumentException("子任务 " + id + " 的测试点序号必须为正整数");
                    }
                    if (caseCount > 0 && c > caseCount) {
                        throw new IllegalArgumentException(
                                "子任务 " + id + " 的测试点序号 " + c + " 超出范围（当前共 " + caseCount + " 个测试点）");
                    }
                    if (!seenLocal.add(c)) {
                        throw new IllegalArgumentException("子任务 " + id + " 内测试点重复: " + c);
                    }
                    if (!usedCases.add(c)) {
                        throw new IllegalArgumentException("测试点 " + c + " 被多个子任务重复分组");
                    }
                    cases.add(c);
                }
            }

            List<String> deps = new ArrayList<>();
            if (src.getDependsOn() != null) {
                for (String d : src.getDependsOn()) {
                    String dep = d == null ? "" : d.trim();
                    if (dep.isEmpty()) {
                        continue;
                    }
                    if (dep.equals(id)) {
                        throw new IllegalArgumentException("子任务 " + id + " 不能依赖自身");
                    }
                    deps.add(dep);
                }
            }

            SubtaskVO vo = new SubtaskVO();
            vo.setId(id);
            vo.setScore(score);
            vo.setType(type);
            vo.setDependsOn(deps);
            vo.setCases(cases);
            normalized.add(vo);
        }

        // 依赖须引用存在的子任务；不得成环
        Map<String, SubtaskVO> byId = new LinkedHashMap<>();
        for (SubtaskVO vo : normalized) {
            byId.put(vo.getId(), vo);
        }
        for (SubtaskVO vo : normalized) {
            for (String dep : vo.getDependsOn()) {
                if (!byId.containsKey(dep)) {
                    throw new IllegalArgumentException("子任务 " + vo.getId() + " 依赖了不存在的子任务: " + dep);
                }
            }
        }
        if (SubtaskScorer.hasCycle(toConfigs(normalized))) {
            throw new IllegalArgumentException("子任务依赖存在环（if 引用成环），请检查");
        }
        return normalized;
    }
}
