package com.ojtime.web.train.dto;

import lombok.Data;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 学情分析 VO：聚合某训练计划下「学生 × 课次 × 题目」的完成情况与提交记录。
 */
@Data
public class TrainLearningProgressVO {

    private Long planId;
    private String planTitle;
    /** 学生列表 */
    private List<StudentInfo> students = new ArrayList<>();
    /** 课次列表（按 seq 排序） */
    private List<LessonInfo> lessons = new ArrayList<>();
    /** 学生 × 课次 的逐行进度（与 students/lessons 对应；前端可用 studentId+nodeId 索引） */
    private List<StudentLessonProgress> rows = new ArrayList<>();

    @Data
    public static class StudentInfo {
        private Long studentId;
        private String username;
        private String realname;
    }

    @Data
    public static class LessonInfo {
        private Long nodeId;
        private Integer seq;
        private String title;
        private int problemCount;
    }

    @Data
    public static class StudentLessonProgress {
        private Long studentId;
        private Long nodeId;
        /** completed | in_progress | not_started | skipped */
        private String status;
        private int solvedCount;
        private int totalCount;
        /** 本课次每道题的详细情况 */
        private List<ProblemProgress> problems = new ArrayList<>();
    }

    @Data
    public static class ProblemProgress {
        private Long problemId;
        private String pid;
        private String title;
        private Integer difficulty;
        private boolean required;
        private boolean solved;
        private int attempts;
        /** 最佳状态（AC/WA/TLE 等） */
        private String bestStatus;
        /** AC 耗时（最短），毫秒；未 AC 为 null */
        private Integer acTimeMs;
        /** 最近一次提交时间 */
        private OffsetDateTime lastSubmitAt;
        /** 提交记录列表（按时间倒序） */
        private List<SubmissionInfo> submissions = new ArrayList<>();
    }

    @Data
    public static class SubmissionInfo {
        private Long recordId;
        private String status;
        private Integer score;
        private Integer timeMs;
        private Integer memoryKb;
        private String language;
        private OffsetDateTime createdAt;
    }
}
