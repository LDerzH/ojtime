package com.ojtime.web.plan.dto;

import com.ojtime.web.plan.entity.StudentKpLog;
import lombok.Data;

import java.time.OffsetDateTime;

/** 状态变化日志视图（单生单点抽屉用）。 */
@Data
public class StudentKpLogVO {

    private Long id;

    private Long studentId;

    private Long kpId;

    /** 允许 null（首次建行即迁移的场景）。 */
    private String fromState;

    private String toState;

    private Long submissionId;

    private Long operatorId;

    private String reason;

    private String note;

    private OffsetDateTime createdAt;

    public static StudentKpLogVO of(StudentKpLog l) {
        StudentKpLogVO vo = new StudentKpLogVO();
        vo.setId(l.getId());
        vo.setStudentId(l.getStudentId());
        vo.setKpId(l.getKpId());
        vo.setFromState(l.getFromState());
        vo.setToState(l.getToState());
        vo.setSubmissionId(l.getSubmissionId());
        vo.setOperatorId(l.getOperatorId());
        vo.setReason(l.getReason());
        vo.setNote(l.getNote());
        vo.setCreatedAt(l.getCreatedAt());
        return vo;
    }
}
