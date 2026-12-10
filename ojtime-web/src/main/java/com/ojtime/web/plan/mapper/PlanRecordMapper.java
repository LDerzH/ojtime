package com.ojtime.web.plan.mapper;

import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * 学习规划对 record 表的只读查询（置于 plan 包保模块隔离，不碰 record 包写入链路）。
 */
public interface PlanRecordMapper {

    /**
     * 该生对该题是否存在任意提交（不限状态，CE 也算）。
     * 放弃按钮前置校验（方案 §3.2② / 对齐点 8）。
     */
    @Select("SELECT EXISTS(SELECT 1 FROM record WHERE user_id = #{studentId} AND problem_id = #{problemId})")
    boolean existsAnyRecord(@Param("studentId") Long studentId, @Param("problemId") Long problemId);
}
