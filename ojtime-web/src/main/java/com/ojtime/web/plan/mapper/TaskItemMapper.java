package com.ojtime.web.plan.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.ojtime.web.plan.dto.PlanTaskItemRow;
import com.ojtime.web.plan.entity.TaskItem;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

/**
 * 任务项 Mapper（方案 §2.5 / §4.1 / §4.2）。
 *
 * <p>终态迁移一律条件 UPDATE（{@code WHERE status='todo'}）保证 ac 终态不可逆、
 * 重复回调幂等；候选查询连题（pid/title）并以 record EXISTS 给出 submitted。</p>
 */
public interface TaskItemMapper extends BaseMapper<TaskItem> {

    /**
     * 组内任务项连题展示（today 接口）。
     * level 取 problem_kp 标注（task_item 表本身不存档位）；
     * submitted = 该生对本题存在任意状态 record（含 CE），用于放弃按钮前置判断。
     */
    @Select("SELECT ti.id AS \"itemId\", ti.group_id AS \"groupId\", ti.problem_id AS \"problemId\", "
            + "       ti.kp_id AS \"kpId\", ti.is_retest AS \"isRetest\", ti.status AS \"status\", "
            + "       ti.finished_at AS \"finishedAt\", "
            + "       p.pid AS pid, p.title AS title, pk.level AS level, "
            + "       EXISTS(SELECT 1 FROM record r "
            + "              WHERE r.user_id = #{studentId} AND r.problem_id = ti.problem_id) AS \"submitted\" "
            + "FROM task_item ti "
            + "JOIN problem p ON p.id = ti.problem_id "
            + "LEFT JOIN problem_kp pk ON pk.problem_id = ti.problem_id "
            + "WHERE ti.group_id = #{groupId} "
            + "ORDER BY ti.id")
    List<PlanTaskItemRow> listRowsByGroup(@Param("groupId") Long groupId,
                                          @Param("studentId") Long studentId);

    /**
     * 条件更新 todo → ac（终态不可逆；重复回调/重测二次命中影响 0 行）。
     */
    @Update("UPDATE task_item SET status = 'ac', finished_at = now() "
            + "WHERE id = #{itemId} AND status = 'todo'")
    int markAcIfTodo(@Param("itemId") Long itemId);

    /**
     * 条件更新 todo → given_up（放弃接口幂等；已 ac 的终态项不可放弃）。
     */
    @Update("UPDATE task_item SET status = 'given_up', finished_at = now() "
            + "WHERE id = #{itemId} AND status = 'todo'")
    int markGivenUpIfTodo(@Param("itemId") Long itemId);

    /**
     * 按 itemId 定位「属于该生当前进行中组」的任务项（放弃接口强校验用）；
     * 不属于本人 open 组（含已完成组/他人组/不存在）一律返回 null。
     */
    @Select("SELECT ti.* FROM task_item ti "
            + "JOIN task_group tg ON tg.id = ti.group_id "
            + "WHERE ti.id = #{itemId} AND tg.student_id = #{studentId} "
            + "  AND tg.finished_at IS NULL LIMIT 1")
    TaskItem findOpenItemForStudent(@Param("itemId") Long itemId,
                                    @Param("studentId") Long studentId);

    /**
     * 该生当前进行中组内、某题的一条 todo 任务项（评测回调定位 item 用）。
     * 理论上一题在一个 open 组内只出现一次，取最早一条保证确定性。
     */
    @Select("SELECT ti.* FROM task_item ti "
            + "JOIN task_group tg ON tg.id = ti.group_id "
            + "WHERE tg.student_id = #{studentId} AND tg.finished_at IS NULL "
            + "  AND ti.problem_id = #{problemId} AND ti.status = 'todo' "
            + "ORDER BY ti.id LIMIT 1")
    TaskItem findOpenTodoByProblem(@Param("studentId") Long studentId,
                                   @Param("problemId") Long problemId);

    /**
     * 最近 N 天内该生任务组出现过的题目 id（§4.2 七天去重；按 task_group.created_at 窗口）。
     */
    @Select("SELECT DISTINCT ti.problem_id FROM task_item ti "
            + "JOIN task_group tg ON tg.id = ti.group_id "
            + "WHERE tg.student_id = #{studentId} "
            + "  AND tg.created_at >= now() - (#{days} || ' days')::interval")
    List<Long> recentProblemIds(@Param("studentId") Long studentId,
                                @Param("days") int days);

    /** 该生对本题是否存在任意状态提交（含 CE；放弃按钮前置校验，方案对齐点 8）。 */
    @Select("SELECT EXISTS(SELECT 1 FROM record WHERE user_id = #{studentId} AND problem_id = #{problemId})")
    boolean hasAnyRecord(@Param("studentId") Long studentId, @Param("problemId") Long problemId);

    /** 组内剩余 todo 数（0 即全终态，可收尾组）。 */
    @Select("SELECT count(*) FROM task_item WHERE group_id = #{groupId} AND status = 'todo'")
    long countTodo(@Param("groupId") Long groupId);
}
