package com.ojtime.web.plan.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.ojtime.web.plan.entity.TaskGroup;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/**
 * 任务组 Mapper。
 *
 * <p>B4 落地：进行中组查询（部分唯一索引 uq_task_group_open 保证每生最多一个）、
 * Asia/Shanghai 自然日完成组数、组内全终态条件收尾。</p>
 */
public interface TaskGroupMapper extends BaseMapper<TaskGroup> {

    /** 取某学生当前进行中（finished_at IS NULL）的任务组；无则 null。 */
    @Select("SELECT * FROM task_group WHERE student_id = #{studentId} AND finished_at IS NULL LIMIT 1")
    TaskGroup findOpen(@Param("studentId") Long studentId);

    /**
     * 今天（Asia/Shanghai 自然日）已完成任务组数（方案 §2.5）。
     * 时间切分一律 AT TIME ZONE 'Asia/Shanghai'，禁止用 UTC/JVM 默认时区。
     */
    @Select("SELECT count(*) FROM task_group "
            + "WHERE student_id = #{studentId} AND finished_at IS NOT NULL "
            + "AND (finished_at AT TIME ZONE 'Asia/Shanghai')::date "
            + "    = (now() AT TIME ZONE 'Asia/Shanghai')::date")
    long countFinishedToday(@Param("studentId") Long studentId);

    /**
     * 组内全部任务项进入终态（无 todo）时收尾任务组；条件 UPDATE 幂等，
     * 已收尾/仍有 todo 时影响 0 行。
     */
    @Update("UPDATE task_group SET finished_at = now() "
            + "WHERE id = #{groupId} AND finished_at IS NULL "
            + "AND NOT EXISTS (SELECT 1 FROM task_item WHERE group_id = #{groupId} AND status = 'todo')")
    int finishIfAllDone(@Param("groupId") Long groupId);
}
