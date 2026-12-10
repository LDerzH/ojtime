package com.ojtime.web.plan.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/** 四态变化日志；fromState 允许 null（首次建行）；reason 见 LogReason。 */
@Data
@TableName("student_kp_log")
public class StudentKpLog {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long studentId;

    private Long kpId;

    private String fromState;

    private String toState;

    /** 评测触发时填；教练操作时为 null。 */
    private Long submissionId;

    /** 教练操作时填；评测触发时为 null。 */
    private Long operatorId;

    private String reason;

    private String note;

    private OffsetDateTime createdAt;
}
