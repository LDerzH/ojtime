package com.ojtime.web.solution.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.ojtime.web.solution.dto.SolutionReviewEvent;
import com.ojtime.web.solution.entity.Solution;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 题解 Mapper。
 */
public interface SolutionMapper extends BaseMapper<Solution> {

    @Insert("""
        INSERT INTO solution_review_event(solution_id, round, action, status, title, content, problem_id, reason, occurred_at)
        VALUES (#{solution.id}, #{solution.reviewRound}, #{action}, #{status}, #{solution.title}, #{solution.content},
                #{solution.problemId}, #{reason}, #{occurredAt})
        """)
    void insertReviewEvent(@Param("solution") Solution solution, @Param("action") String action,
                           @Param("status") String status, @Param("reason") String reason,
                           @Param("occurredAt") OffsetDateTime occurredAt);

    @Select("""
        SELECT id, round, action, status, title, content, problem_id, reason, occurred_at
        FROM solution_review_event
        WHERE solution_id = #{id} AND (#{before} = 0 OR id < #{before})
        ORDER BY id DESC LIMIT 11
        """)
    List<SolutionReviewEvent> reviewHistory(@Param("id") Long id, @Param("before") long before);


    @org.apache.ibatis.annotations.Select("select exists(select 1 from journey_waiting_for_attempt(#{uid}) where problem_id=#{pid})")
    boolean awaitsAttempt(@org.apache.ibatis.annotations.Param("uid") long uid, @org.apache.ibatis.annotations.Param("pid") long pid);

    @org.apache.ibatis.annotations.Select("select exists(select 1 from contest c join contest_problem p on p.contest_id=c.id where c.journey_student_id=#{uid} and p.problem_id=#{pid} and not c.deleted and c.end_at>now())")
    boolean activeAssessment(@org.apache.ibatis.annotations.Param("uid") long uid, @org.apache.ibatis.annotations.Param("pid") long pid);

    @org.apache.ibatis.annotations.Update("""
        with logged as (
          insert into journey_review_view(assignment_id,problem_id)
          select j.contest_id,cp.problem_id from journey_assignment j join contest c on c.id=j.contest_id
          join contest_problem cp on cp.contest_id=c.id where j.student_id=#{uid} and cp.problem_id=#{pid}
          and not c.deleted and c.end_at<=now() on conflict do nothing
        )
        update journey_item i set help_seen_at=coalesce(i.help_seen_at,now())
        from journey_assignment j cross join lateral journey_windows(j.contest_id) w
        where i.stage_id=w.stage_id and i.problem_id=#{pid} and j.student_id=#{uid} and w.opened is not null
        """)
    void noteView(@org.apache.ibatis.annotations.Param("uid") long uid, @org.apache.ibatis.annotations.Param("pid") long pid);
}
