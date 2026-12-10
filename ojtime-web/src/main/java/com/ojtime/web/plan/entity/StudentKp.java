package com.ojtime.web.plan.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/** 每生每点一行的掌握状态；无行语义=unlearned，首次事件时懒建。state 见 KpState。 */
@Data
@TableName("student_kp")
public class StudentKp {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long studentId;

    private Long kpId;

    /** unlearned / learning / retest / mastered。 */
    private String state;

    /** 当前学习周期内「自己做出」累计。 */
    private Integer solved;

    /** 其中提高题数。 */
    private Integer solvedAdv;

    /** 连续没做出（第二步自动降级用，第一步先计着）。 */
    private Integer failStreak;

    /** 进入待复测时刻 + 间隔天数的到期点。 */
    private OffsetDateTime retestDueAt;

    /** 进入当前状态的时刻。 */
    private OffsetDateTime stateSince;

    private OffsetDateTime createdAt;

    private OffsetDateTime updatedAt;
}
