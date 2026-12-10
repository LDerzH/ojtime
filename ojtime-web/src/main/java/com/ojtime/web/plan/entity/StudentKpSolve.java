package com.ojtime.web.plan.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 「自己做出」计数幂等台账（方案 §2.8，第 15 张表）。
 *
 * <p>一题一生只入账一次（uq_student_kp_solve），重测/重复回调靠唯一键去重；
 * solved/solved_adv 可随时由本表重算对账。</p>
 */
@Data
@TableName("student_kp_solve")
public class StudentKpSolve {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long studentId;

    private Long problemId;

    private Long kpId;

    /** basic / adv。 */
    private String level;

    /** 触发入账的提交 id。 */
    private Long submissionId;

    private Boolean counted;

    private OffsetDateTime createdAt;
}
