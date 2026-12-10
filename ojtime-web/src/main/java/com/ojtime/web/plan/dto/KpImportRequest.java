package com.ojtime.web.plan.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 标签导入请求（POST /api/admin/kps/import-from-tags）。
 *
 * <p>两种用法：</p>
 * <ul>
 *   <li>{@code dryRun=true} 只预览，不落库；</li>
 *   <li>{@code dryRun=false} 同入参落库，返回结构与预览完全一致（额外带写入计数与 kp id）。</li>
 * </ul>
 *
 * <p>{@code tagIds} 为空时默认选中「全部 knowledge 维度叶子标签中未被建议排除的」——
 * 方便教练先看全量预览再勾选。</p>
 */
@Data
public class KpImportRequest {

    /** 保留（要转成知识点）的标签 id 列表；为空 = 使用默认建议集合。 */
    private List<Long> tagIds = new ArrayList<>();

    /** 合并组：组内多个标签合并成一个知识点，如 [[17,18],[24,25]]。 */
    private List<List<Long>> mergeGroups = new ArrayList<>();

    /** 重命名：tagId → 知识点名称（合并组用组内任一标签 id 指定组名）。 */
    private Map<Long, String> names = new LinkedHashMap<>();

    /** 是否只预览（默认 true，防误落库）。 */
    private Boolean dryRun = Boolean.TRUE;

    /** 难度阈值覆盖（null 时读 plan.convert.adv-min-difficulty，默认 3）。 */
    private Integer threshold;

    /** 已标注题是否允许被导入结果覆盖（默认 true，按方案 §3.3 ⑤ 的 upsert 口径）。 */
    private Boolean overwriteExistingLabel = Boolean.TRUE;
}
