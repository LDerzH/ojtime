package com.ojtime.web.plan.enums;

import java.util.Set;

/**
 * 任务组内题目状态（落库 {@code task_item.status}）。
 *
 * <ul>
 *   <li>{@link #TODO} 待做（唯一可迁移的中间态）</li>
 *   <li>{@link #AC} 已通过（终态，不可逆）</li>
 *   <li>{@link #GIVEN_UP} 已放弃（终态；前置条件：该生该题至少 1 条 record）</li>
 * </ul>
 */
public final class TaskItemStatus {

    /** 待做。 */
    public static final String TODO = "todo";
    /** 已通过。 */
    public static final String AC = "ac";
    /** 已放弃。 */
    public static final String GIVEN_UP = "given_up";

    /** 全量合法值（与库 CHECK 约束保持一致）。 */
    public static final Set<String> ALL = Set.of(TODO, AC, GIVEN_UP);

    private TaskItemStatus() {
    }

    /** 是否合法任务项状态。 */
    public static boolean isValid(String status) {
        return status != null && ALL.contains(status);
    }
}
