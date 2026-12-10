package com.ojtime.web.record.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.ojtime.web.record.entity.Record;
import lombok.Data;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

/**
 * 提交记录 Mapper。
 */
public interface RecordMapper extends BaseMapper<Record> {

    /** 取最早的一条 WAITING 记录（调度器轮询用）。 */
    @Select("SELECT * FROM record WHERE status = 'WAITING' ORDER BY created_at ASC LIMIT 1")
    Record selectOneWaiting();

    /**
     * 原子抢占：把 WAITING 置为 JUDGING，并记录抢单时刻 {@code judging_at = now()}。
     *
     * <p>抢单时刻用于运行期「判题超时回收」（见
     * {@link #recycleTimedOutJudging(long)}）；判完（{@link #finish}）保留该列便于排查。</p>
     *
     * @return 受影响行数（1=抢占成功，0=已被他人抢占）
     */
    @Update("UPDATE record SET status = 'JUDGING', judging_at = now(), judge_attempt = CAST(#{attempt} AS uuid) " +
            "WHERE id = #{id} AND status = 'WAITING'")
    int claim(@Param("id") Long id, @Param("attempt") String attempt);

    @Select("SELECT id FROM record WHERE id = #{id} AND status = 'JUDGING' " +
            "AND judge_attempt = CAST(#{attempt} AS uuid) FOR UPDATE")
    Long lockAttempt(@Param("id") Long id, @Param("attempt") String attempt);

    /**
     * 回写判题最终结果。
     */
    @Update("UPDATE record SET status = #{status}, score = #{score}, time_ms = #{timeMs}, " +
            "memory_kb = #{memoryKb}, compiler_msg = #{compilerMsg}, judged_at = now() " +
            "WHERE id = #{id}")
    int finish(@Param("id") Long id,
               @Param("status") String status,
               @Param("score") Integer score,
               @Param("timeMs") Integer timeMs,
               @Param("memoryKb") Integer memoryKb,
               @Param("compilerMsg") String compilerMsg);

    @Update("UPDATE record SET subtask_results = #{json} WHERE id = #{id}")
    int updateSubtaskResults(@Param("id") Long id, @Param("json") String json);

    /**
     * 某用户「去重已 AC 且题目未软删」的题数（徽章授予口径，与进度看板一致）。
     */
    @Select("SELECT count(DISTINCT r.problem_id) FROM record r " +
            "JOIN problem p ON p.id = r.problem_id AND p.deleted = false " +
            "WHERE r.user_id = #{userId} AND r.status = 'AC'")
    long countAcDistinctProblems(@Param("userId") Long userId);

    /** 指定状态的提交条数（状态页队列展示：WAITING / JUDGING）。 */
    @Select("SELECT count(*) FROM record WHERE status = #{status}")
    long countByStatus(@Param("status") String status);

    /** 今日提交数（Asia/Shanghai 自然日）。 */
    @Select("SELECT count(*) FROM record WHERE created_at >= " +
            "(date_trunc('day', now() AT TIME ZONE 'Asia/Shanghai') AT TIME ZONE 'Asia/Shanghai')")
    long countTodaySubmit();

    /** 今日 AC 数（Asia/Shanghai 自然日）。 */
    @Select("SELECT count(*) FROM record WHERE status = 'AC' AND created_at >= " +
            "(date_trunc('day', now() AT TIME ZONE 'Asia/Shanghai') AT TIME ZONE 'Asia/Shanghai')")
    long countTodayAc();

    /**
     * 重测：把记录重置为 WAITING（清空上次判题结果），交由调度器重新拉取。
     *
     * <p>同时累加重测次数并记录最近重测时间（见 schema-stage30）。</p>
     */
    @Update("UPDATE record SET status = 'WAITING', score = 0, time_ms = NULL, memory_kb = NULL, " +
            "compiler_msg = NULL, judged_at = NULL, subtask_results = NULL, " +
            "rejudge_count = rejudge_count + 1, " +
            "last_rejudge_at = now() WHERE id = #{id}")
    int resetForRejudge(@Param("id") Long id);

    /**
     * 整题重测：把某题<b>全部非 JUDGING</b> 的记录重置为 WAITING。
     *
     * <p>跳过 JUDGING 的记录，避免判题中途状态错乱；同时累加重测次数并记录最近重测时间。</p>
     *
     * @return 受影响行数
     */
    @Update("UPDATE record SET status = 'WAITING', score = 0, time_ms = NULL, memory_kb = NULL, " +
            "compiler_msg = NULL, judged_at = NULL, subtask_results = NULL, " +
            "rejudge_count = rejudge_count + 1, " +
            "last_rejudge_at = now() WHERE problem_id = #{problemId} AND status <> 'JUDGING'")
    int resetForRejudgeByProblem(@Param("problemId") Long problemId);

    /**
     * 启动自愈：把全部滞留的 JUDGING 记录恢复为 WAITING（清空上次判题结果），
     * 交由调度器重新判。
     *
     * <p>用于服务在判题中途重启、已抢单（status='JUDGING'）的记录无人接手而永久卡住的场景。
     * 与重测不同，<b>不动</b> {@code rejudge_count} / {@code last_rejudge_at}（这是故障恢复，不是重测）。
     * 调用方需先清理这些记录的 {@code record_case} 明细（见
     * {@link RecordCaseMapper#deleteJudgingCaseDetails()}）。</p>
     *
     * @return 恢复的记录条数
     */
    @Update("UPDATE record SET status = 'WAITING', score = 0, time_ms = NULL, memory_kb = NULL, " +
            "compiler_msg = NULL, judged_at = NULL, subtask_results = NULL WHERE status = 'JUDGING'")
    int recoverJudgingToWaiting();

    /**
     * 运行期超时回收：把抢单时刻早于「现在 - 阈值」的 JUDGING 记录重置为 WAITING，
     * 交由调度器重新判（清空上次判题结果与抢单时刻，下次 claim 会重写 judging_at）。
     *
     * <p>用于判题线程运行中假死/OOM（进程不退出）导致记录永久卡 JUDGING 的兜底；
     * 与启动自愈（{@link #recoverJudgingToWaiting()}，覆盖服务重启）互补。</p>
     *
     * <p>阈值必须<b>远大于</b>最长正常判题时间，避免误伤正在判的正常记录。
     * 调用方需先清理这些记录的 {@code record_case} 明细（见
     * {@link RecordCaseMapper#deleteTimedOutJudgingCaseDetails(long)}），谓词保持一致，保证幂等。</p>
     *
     * <p>不改变 {@code rejudge_count} / {@code last_rejudge_at}（这是故障恢复，不是人工重测）。</p>
     *
     * @param timeoutSeconds 判定超时的秒数（JUDGING 持续超过该时长即视为卡死）
     * @return 回收的记录条数
     */
    @Update("UPDATE record SET status = 'WAITING', score = 0, time_ms = NULL, memory_kb = NULL, " +
            "compiler_msg = NULL, judged_at = NULL, judging_at = NULL, subtask_results = NULL " +
            "WHERE status = 'JUDGING' AND judging_at IS NOT NULL " +
            "AND judging_at < now() - make_interval(secs => #{timeoutSeconds})")
    int recycleTimedOutJudging(@Param("timeoutSeconds") long timeoutSeconds);

    /** 某题的提交记录总数（不分状态）。 */
    @Select("SELECT count(*) FROM record WHERE problem_id = #{problemId}")
    long countByProblem(@Param("problemId") Long problemId);

    /** 某场比赛的全部提交数（阶段179）。 */
    @Select("SELECT count(*) FROM record WHERE contest_id = #{contestId}")
    long countByContest(@Param("contestId") Long contestId);

    /** 某场比赛正在 JUDGING 的提交数（阶段179，重测时跳过）。 */
    @Select("SELECT count(*) FROM record WHERE contest_id = #{contestId} AND status = 'JUDGING'")
    long countJudgingByContest(@Param("contestId") Long contestId);

    /** 整场重测：把某场比赛的全部非 JUDGING 提交重置为 WAITING（阶段179）。 */
    @Update("UPDATE record SET status = 'WAITING', score = 0, time_ms = NULL, memory_kb = NULL, "
            + "compiler_msg = NULL, judged_at = NULL, subtask_results = NULL, "
            + "rejudge_count = rejudge_count + 1, "
            + "last_rejudge_at = now() WHERE contest_id = #{contestId} AND status <> 'JUDGING'")
    int resetForRejudgeByContest(@Param("contestId") Long contestId);

    /** 某题当前处于 JUDGING（判题中）的记录数。 */
    @Select("SELECT count(*) FROM record WHERE problem_id = #{problemId} AND status = 'JUDGING'")
    long countJudgingByProblem(@Param("problemId") Long problemId);

    /**
     * 批量取题目统计：AC 提交次数与总提交次数（同维度，通过率 = AC次数/提交次数）。
     *
     * <p>返回列：problem_id / ac_count（AC 提交次数） / attempts（总提交次数）。只返回有提交的题目；
     * 调用方需对未出现的题目补 0。</p>
     */
    @Select("<script>" +
            "SELECT r.problem_id AS problemId, " +
            "count(CASE WHEN r.status = 'AC' THEN 1 END) AS acUsers, " +
            "count(*) AS attempts " +
            "FROM record r WHERE r.problem_id IN " +
            "<foreach collection='problemIds' item='pid' open='(' separator=',' close=')'>#{pid}</foreach> " +
            "GROUP BY r.problem_id</script>")
    List<ProblemStat> selectProblemStats(@Param("problemIds") List<Long> problemIds);

    /**
     * 某题全部提交记录（按 id 升序）中指定状态的条数。
     *
     * <p>重测统计少用，保留通用入口。</p>
     */
    @Select("SELECT count(*) FROM record WHERE problem_id = #{problemId} AND status = #{status}")
    long countByProblemAndStatus(@Param("problemId") Long problemId, @Param("status") String status);

    /** 题目统计投影（problemId / acUsers / attempts）。 */
    @Data
    class ProblemStat {
        private Long problemId;
        private Long acUsers;
        private Long attempts;
    }

    /**
     * 某用户在给定题目集合上的提交状态聚合：最高分 + 是否 AC。
     *
     * <p>只统计「已出结果」的提交（排除 WAITING / COMPILING / JUDGING 等未定状态），
     * 避免把判题中的 0 分当成真实得分。返回行仅覆盖有已判提交的题目，
     * 调用方需对未出现的题目按「无提交」处理。用一次 group by 查询，避免 N+1。</p>
     */
    @Select("<script>" +
            "SELECT r.problem_id AS problemId, max(r.score) AS maxScore, " +
            "bool_or(r.status = 'AC') AS ac " +
            "FROM record r WHERE r.user_id = #{userId} " +
            "AND r.status NOT IN ('WAITING','COMPILING','JUDGING') " +
            "AND r.problem_id IN " +
            "<foreach collection='problemIds' item='p' open='(' separator=',' close=')'>#{p}</foreach> " +
            "GROUP BY r.problem_id</script>")
    List<UserProblemStatus> selectUserProblemStatuses(@Param("userId") Long userId,
                                                      @Param("problemIds") List<Long> problemIds);

    /** 用户逐题提交状态投影（{@link #selectUserProblemStatuses}）。 */
    @Data
    class UserProblemStatus {
        private Long problemId;
        /** 已判提交中的最高分；无已判提交为 null */
        private Integer maxScore;
        /** 是否存在任一 AC 提交 */
        private Boolean ac;
    }}
