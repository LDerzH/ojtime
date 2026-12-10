package com.ojtime.web.train.mapper;

import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.OffsetDateTime;
import java.util.List;

/** 训练模块专用联查（学生历史 / 进度 / 周期分析）。 */
public interface TrainQueryMapper {

    /** 某学生已 AC 的题目 id（去重）。 */
    @Select("SELECT DISTINCT problem_id FROM record WHERE user_id = #{userId} AND status = 'AC'")
    List<Long> selectAcProblemIds(@Param("userId") Long userId);

    /**
     * 某班级内「任一成员」已 AC 的题目 id（去重）。
     *
     * <p>班级范围选题时一次性聚合全班成员的 AC 题，避免逐人查询。</p>
     */
    @Select("SELECT DISTINCT r.problem_id FROM record r "
            + "JOIN clazz_member cm ON cm.user_id = r.user_id "
            + "WHERE cm.clazz_id = #{clazzId} AND r.status = 'AC'")
    List<Long> selectAcProblemIdsByClazz(@Param("clazzId") Long clazzId);

    /** 某学生做过的题目 id（去重，任意状态）。 */
    @Select("SELECT DISTINCT problem_id FROM record WHERE user_id = #{userId}")
    List<Long> selectTouchedProblemIds(@Param("userId") Long userId);

    /** 某学生在给定题目集合中已 AC 的题目 id（用于节点完成判定）。 */
    @Select("<script>"
            + "SELECT DISTINCT problem_id FROM record WHERE user_id = #{userId} AND status = 'AC' "
            + "AND problem_id IN "
            + "<foreach collection='ids' item='id' open='(' separator=',' close=')'>#{id}</foreach>"
            + "</script>")
    List<Long> selectAcProblemIdsIn(@Param("userId") Long userId, @Param("ids") List<Long> ids);

    /**
     * 某学生在给定时间窗内的逐题统计：尝试次数、是否 AC、AC 最短耗时。
     *
     * <p>用于周期分析（卡点题/尝试异常/平均耗时）。若 {@code ids} 非空则限定题目集合。</p>
     */
    @Select("<script>"
            + "SELECT problem_id AS problemId, COUNT(*) AS attempts, "
            + "BOOL_OR(status = 'AC') AS solved, "
            + "MIN(CASE WHEN status = 'AC' THEN time_ms END) AS acTimeMs "
            + "FROM record WHERE user_id = #{userId} "
            + "<if test='since != null'> AND created_at &gt;= #{since} </if>"
            + "<if test='ids != null and ids.size() &gt; 0'> AND problem_id IN "
            + "<foreach collection='ids' item='id' open='(' separator=',' close=')'>#{id}</foreach>"
            + "</if>"
            + " GROUP BY problem_id"
            + "</script>")
    List<RecordStatRow> selectRecordStats(@Param("userId") Long userId,
                                          @Param("since") OffsetDateTime since,
                                          @Param("ids") List<Long> ids);

    /**
     * 某学生在给定题目集合中的所有提交记录（按创建时间倒序）。
     * 用于学情分析的提交明细。
     */
    @Select("<script>"
            + "SELECT id, problem_id AS problemId, status, score, time_ms AS timeMs, "
            + "memory_kb AS memoryKb, language, created_at AS createdAt "
            + "FROM record WHERE user_id = #{userId} "
            + "<if test='ids != null and ids.size() &gt; 0'> AND problem_id IN "
            + "<foreach collection='ids' item='id' open='(' separator=',' close=')'>#{id}</foreach>"
            + "</if>"
            + " ORDER BY created_at DESC"
            + "</script>")
    List<SubmissionRow> selectSubmissions(@Param("userId") Long userId,
                                          @Param("ids") List<Long> ids);

    /** 某学生每题的最佳状态 + 最后提交时间（用于学情总览）。 */
    @Select("<script>"
            + "SELECT problem_id AS problemId, "
            + "BOOL_OR(status = 'AC') AS solved, "
            + "COUNT(*) AS attempts, "
            + "MIN(CASE WHEN status = 'AC' THEN time_ms END) AS acTimeMs, "
            + "MAX(created_at) AS lastSubmitAt, "
            + "(SELECT status FROM record r2 WHERE r2.user_id = r.user_id AND r2.problem_id = r.problem_id "
            + " ORDER BY CASE r2.status WHEN 'AC' THEN 0 WHEN 'WA' THEN 1 WHEN 'TLE' THEN 2 "
            + " WHEN 'MLE' THEN 3 WHEN 'RE' THEN 4 WHEN 'CE' THEN 5 ELSE 6 END, r2.created_at DESC LIMIT 1) AS bestStatus "
            + "FROM record r WHERE user_id = #{userId} "
            + "<if test='ids != null and ids.size() &gt; 0'> AND problem_id IN "
            + "<foreach collection='ids' item='id' open='(' separator=',' close=')'>#{id}</foreach>"
            + "</if>"
            + " GROUP BY problem_id, user_id"
            + "</script>")
    List<ProblemStatRow> selectProblemStats(@Param("userId") Long userId,
                                            @Param("ids") List<Long> ids);

    /** 提交明细行（学情分析用）。 */
    class SubmissionRow {
        private Long id;
        private Long problemId;
        private String status;
        private Integer score;
        private Integer timeMs;
        private Integer memoryKb;
        private String language;
        private OffsetDateTime createdAt;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public Long getProblemId() { return problemId; }
        public void setProblemId(Long problemId) { this.problemId = problemId; }
        public String getStatus() { return status; }
        public void setStatus(String status) { this.status = status; }
        public Integer getScore() { return score; }
        public void setScore(Integer score) { this.score = score; }
        public Integer getTimeMs() { return timeMs; }
        public void setTimeMs(Integer timeMs) { this.timeMs = timeMs; }
        public Integer getMemoryKb() { return memoryKb; }
        public void setMemoryKb(Integer memoryKb) { this.memoryKb = memoryKb; }
        public String getLanguage() { return language; }
        public void setLanguage(String language) { this.language = language; }
        public OffsetDateTime getCreatedAt() { return createdAt; }
        public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
    }

    /** 题目统计行（学情分析用：每题的尝试数、最佳状态、最后提交时间等）。 */
    class ProblemStatRow {
        private Long problemId;
        private Boolean solved;
        private Integer attempts;
        private Integer acTimeMs;
        private OffsetDateTime lastSubmitAt;
        private String bestStatus;

        public Long getProblemId() { return problemId; }
        public void setProblemId(Long problemId) { this.problemId = problemId; }
        public Boolean getSolved() { return solved; }
        public void setSolved(Boolean solved) { this.solved = solved; }
        public Integer getAttempts() { return attempts; }
        public void setAttempts(Integer attempts) { this.attempts = attempts; }
        public Integer getAcTimeMs() { return acTimeMs; }
        public void setAcTimeMs(Integer acTimeMs) { this.acTimeMs = acTimeMs; }
        public OffsetDateTime getLastSubmitAt() { return lastSubmitAt; }
        public void setLastSubmitAt(OffsetDateTime lastSubmitAt) { this.lastSubmitAt = lastSubmitAt; }
        public String getBestStatus() { return bestStatus; }
        public void setBestStatus(String bestStatus) { this.bestStatus = bestStatus; }
    }
}
