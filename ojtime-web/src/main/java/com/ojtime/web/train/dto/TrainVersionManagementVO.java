package com.ojtime.web.train.dto;

import lombok.Data;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/** 版本管理（功能8）：当前版本 + 历史 + 学生版本绑定概览。 */
@Data
public class TrainVersionManagementVO {
    private Long planId;
    private String planTitle;
    /** 当前版本号。 */
    private Integer currentVersion;
    /** 历史版本列表。 */
    private List<TrainPlanVersionVO> versions = new ArrayList<>();
    /** 已绑定版本的学生数（version_id 非空）。 */
    private Integer boundStudentCount;
    /** 跟随最新版本的学生数（version_id 为空）。 */
    private Integer followingStudentCount;
    /** 学生版本绑定明细。 */
    private List<StudentVersionRow> students = new ArrayList<>();

    @Data
    public static class StudentVersionRow {
        private Long studentId;
        private String username;
        private String realname;
        /** 绑定的版本号；null=跟随最新。 */
        private Integer version;
        private Long versionId;
        /** 绑定时间。 */
        private OffsetDateTime boundAt;
        /** 是否为最新版本。 */
        private Boolean latest;
    }
}
