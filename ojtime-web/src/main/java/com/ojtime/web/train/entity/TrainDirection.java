package com.ojtime.web.train.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/** 训练方向（表 train_direction，与 plan 1:1）。tag_ids 存 JSON 数组字符串。 */
@Data
@TableName("train_direction")
public class TrainDirection {

    @TableId(type = IdType.INPUT)
    private Long planId;

    private String tagIds;

    private Integer difficultyMin;

    private Integer difficultyMax;

    private String description;

    /** P4：教师自然语言意向（意向驱动选题）。 */
    private String intent;

    /** P4：AI 对意向的解析结果 JSON（回显给教师确认）。 */
    private String aiAnalysis;

    private OffsetDateTime updatedAt;
}
