package com.ojtime.web.plan.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/** 缺题登记；open 态按 (kpId, level) 部分唯一索引合并。status 见 GapStatus。 */
@Data
@TableName("problem_gap")
public class ProblemGap {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long kpId;

    /** basic / adv。 */
    private String level;

    /** 受影响学生数（触发时 distinct 学生重算）。 */
    private Integer studentCount;

    /** open / closed。 */
    private String status;

    private OffsetDateTime createdAt;

    private OffsetDateTime closedAt;
}
