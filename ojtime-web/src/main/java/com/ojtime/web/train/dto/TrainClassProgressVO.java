package com.ojtime.web.train.dto;

import lombok.Data;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 班级进度看板 VO（按训练计划 + 班级维度）。
 */
@Data
public class TrainClassProgressVO {
    private Long planId;
    private String planTitle;
    private Long clazzId;
    private String clazzName;
    /** 总课次数。 */
    private Integer totalLessons;
    /** 总题数。 */
    private Integer totalProblems;
    /** 平均进度（0-100）。 */
    private Double avgProgress;
    /** 完成率（已完成全部课次的学生比例，0-100）。 */
    private Double completionRate;
    /** 活跃人数（近7天有提交的学生数）。 */
    private Integer activeCount;
    /** 总学生数。 */
    private Integer totalStudents;
    /** 逾期学生数。 */
    private Integer overdueCount;

    private List<StudentProgressRow> students = new ArrayList<>();

    @Data
    public static class StudentProgressRow {
        private Long studentId;
        private String username;
        private String realname;
        /** 当前课次序号。 */
        private Integer currentSeq;
        /** 当前课次标题。 */
        private String currentLessonTitle;
        /** 已完成课次数。 */
        private Integer completedLessons;
        /** 总课次数。 */
        private Integer totalLessons;
        /** 已 AC 题数。 */
        private Integer acProblems;
        /** 总题数。 */
        private Integer totalProblems;
        /** 进度百分比（0-100）。 */
        private Double progress;
        /** 最近活跃时间。 */
        private OffsetDateTime lastActiveAt;
        /** 连续卡了几天（≥3天标记为停滞）。 */
        private Integer stuckDays;
        /** 状态：normal | ahead | behind | stagnant | overdue */
        private String status;
        /** 当前课次是否逾期。 */
        private Boolean overdue;
        /** 当前课次截止日期。 */
        private OffsetDateTime currentDeadline;
        /** 学号。 */
        private String studentNo;
    }
}
