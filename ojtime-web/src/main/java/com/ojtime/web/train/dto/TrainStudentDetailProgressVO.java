package com.ojtime.web.train.dto;

import lombok.Data;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 学生训练详细进度统计（每题详细表现 + 整体统计）。
 */
@Data
public class TrainStudentDetailProgressVO {
    private Long planId;
    private String planTitle;
    private Long studentId;
    private String username;
    private String realname;

    // 整体统计
    /** 总提交次数。 */
    private Integer totalSubmissions;
    /** AC 率（0-100）。 */
    private Double acRate;
    /** 总用时（分钟，从首次提交到最后一次AC的累计有效时间）。 */
    private Integer totalTimeMinutes;
    /** 平均每题用时（分钟）。 */
    private Double avgTimePerProblem;
    /** 正确率（AC题数/总题数，0-100）。 */
    private Double correctRate;
    /** 掌握的知识点数。 */
    private Integer masteredTags;
    /** 总知识点数。 */
    private Integer totalTags;

    private List<LessonDetail> lessons = new ArrayList<>();

    @Data
    public static class LessonDetail {
        private Long nodeId;
        private Integer seq;
        private String title;
        private String status;
        private List<ProblemDetail> problems = new ArrayList<>();
    }

    @Data
    public static class ProblemDetail {
        private Long problemId;
        private String pid;
        private String title;
        private Integer difficulty;
        private Boolean required;
        /** 提交次数。 */
        private Integer submissionCount;
        /** 是否 AC。 */
        private Boolean solved;
        /** 首次 AC 用时（分钟，从首次提交到 AC 的时间；未 AC 为 null）。 */
        private Integer firstAcTimeMinutes;
        /** 错误次数（提交 - AC，取非 AC 提交数）。 */
        private Integer wrongCount;
        /** 涉及知识点标签。 */
        private List<String> tags = new ArrayList<>();
        /** 首次提交时间。 */
        private OffsetDateTime firstSubmitAt;
        /** 最后提交时间。 */
        private OffsetDateTime lastSubmitAt;
    }
}
