package com.ojtime.web.reaction.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 通用点赞（题解 / 讨论）。唯一 (target_type, target_id, user_id)。
 */
@Data
@TableName("reaction")
public class Reaction {

    @TableId(type = IdType.INPUT)
    private Long id;

    /** solution | discussion */
    private String targetType;

    private Long targetId;

    private Long userId;

    private OffsetDateTime createdAt;
}
