package com.ojtime.web.plan.dto;

import lombok.Data;

import java.util.List;

/**
 * 教练批量改状态 / 批量设起点请求（方案 §3.3 ⑨）。
 *
 * <p>单事务、多学生 × 多知识点笛卡尔展开；目标态四态合法（教练手动任意 → 任意）。
 * reason 白名单：manual / init / batch_init（默认 batch_init）。</p>
 */
@Data
public class StudentKpStateBatchRequest {

    private List<Item> items;

    /** manual / init / batch_init，可空（默认 batch_init）。 */
    private String reason;

    /** 备注，原样写入 student_kp_log.note。 */
    private String note;

    @Data
    public static class Item {

        private List<Long> studentIds;

        private List<Long> kpIds;

        /** unlearned / learning / retest / mastered。 */
        private String toState;
    }
}
