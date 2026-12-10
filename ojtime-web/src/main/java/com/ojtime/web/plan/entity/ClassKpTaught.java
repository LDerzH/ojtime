package com.ojtime.web.plan.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/** 班级已讲授知识点；(class_id, kp_id) 唯一，重复勾选幂等刷新。 */
@Data
@TableName("class_kp_taught")
public class ClassKpTaught {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long classId;

    private Long kpId;

    private OffsetDateTime taughtAt;

    /** 勾选操作教练。 */
    private Long operatorId;
}
