package com.ojtime.web.problem.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/**
 * 题目-标签关联（表 {@code problem_tag(problem_id, tag_id)}）。
 *
 * <p>复合主键（problem_id, tag_id），不使用 MyBatis-Plus 的 BaseMapper CRUD，
 * 读写统一走 {@code ProblemTagRefMapper} 的自定义 SQL。</p>
 */
@Data
@TableName("problem_tag")
public class ProblemTagRef {

    private Long problemId;

    private Long tagId;
}
