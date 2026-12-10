package com.ojtime.web.train.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/** 训练计划（表 train_plan）。 */
@Data
@TableName("train_plan")
public class TrainPlan {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String title;

    /** 负责教师（创建者）。 */
    private Long ownerTeacherId;

    /** class | student */
    private String scope;

    private Long clazzId;

    private Long studentId;

    /** draft | active | archived */
    private String status;

    /** P2：版本号（采纳建议→下一课次生效时递增）。 */
    private Integer version;

    /** P2：生效时间（用于推算应完成进度）。 */
    private OffsetDateTime activatedAt;

    /** 155：来源于哪个教学计划阶段（自由模式为 null）。 */
    private Long teachStageId;

    /** 155：训练来源 free | teach_plan。 */
    private String source;

    /** 是否为模板（模板不出现在普通列表里，可从模板创建新计划）。 */
    private Boolean isTemplate;

    private Boolean deleted;

    private OffsetDateTime createdAt;

    private OffsetDateTime updatedAt;
}
