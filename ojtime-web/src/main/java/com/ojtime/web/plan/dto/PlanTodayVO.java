package com.ojtime.web.plan.dto;

import lombok.Data;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * GET /api/plan/today 响应（方案 §3.2①）。
 * empty=true 时 group/items 为空、emptyReason 给出原因，前端展示「暂时没有新任务」。
 */
@Data
public class PlanTodayVO {

    private GroupBrief group;
    private List<Item> items;
    private long completedGroupsToday;
    private boolean empty;
    private String emptyReason;

    /** 任务组简要信息。 */
    @Data
    public static class GroupBrief {
        private Long id;
        private OffsetDateTime createdAt;
        private OffsetDateTime finishedAt;
    }

    /** 任务项（含题目信息与提交标记）。 */
    @Data
    public static class Item {
        private Long itemId;
        private Long problemId;
        private String pid;
        private String title;
        private Long kpId;
        /** basic / adv。 */
        private String level;
        private Boolean isRetest;
        /** todo / ac / given_up。 */
        private String status;
        /** 该生是否已提交过本题（record EXISTS，含 CE）。 */
        private Boolean submitted;
        /** 是否已经通过（status=ac 的便捷字段）。 */
        private Boolean ac;
    }
}
