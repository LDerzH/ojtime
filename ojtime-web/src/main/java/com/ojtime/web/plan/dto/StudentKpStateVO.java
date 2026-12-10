package com.ojtime.web.plan.dto;

import com.ojtime.web.plan.entity.StudentKp;
import com.ojtime.web.plan.enums.KpState;
import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 学生知识点状态视图。
 *
 * <p>关键语义：student_kp 无行 = {@link KpState#UNLEARNED}。
 * {@link #ofMissing} 合成零值行返回，让前端/看板无需区分「无行」与「有行」。</p>
 */
@Data
public class StudentKpStateVO {

    private Long studentId;

    private Long kpId;

    private String state;

    private Integer solved;

    private Integer solvedAdv;

    private Integer failStreak;

    private OffsetDateTime retestDueAt;

    private OffsetDateTime stateSince;

    private OffsetDateTime createdAt;

    private OffsetDateTime updatedAt;

    /** 是否为「无 student_kp 行」的合成未学行（懒建语义）。 */
    private boolean virtual;

    /** 实体行 → 视图。 */
    public static StudentKpStateVO of(StudentKp sk) {
        StudentKpStateVO vo = new StudentKpStateVO();
        vo.setStudentId(sk.getStudentId());
        vo.setKpId(sk.getKpId());
        vo.setState(sk.getState());
        vo.setSolved(sk.getSolved());
        vo.setSolvedAdv(sk.getSolvedAdv());
        vo.setFailStreak(sk.getFailStreak());
        vo.setRetestDueAt(sk.getRetestDueAt());
        vo.setStateSince(sk.getStateSince());
        vo.setCreatedAt(sk.getCreatedAt());
        vo.setUpdatedAt(sk.getUpdatedAt());
        vo.setVirtual(false);
        return vo;
    }

    /** 无行时的合成未学视图（不写库）。 */
    public static StudentKpStateVO ofMissing(Long studentId, Long kpId) {
        StudentKpStateVO vo = new StudentKpStateVO();
        vo.setStudentId(studentId);
        vo.setKpId(kpId);
        vo.setState(KpState.UNLEARNED);
        vo.setSolved(0);
        vo.setSolvedAdv(0);
        vo.setFailStreak(0);
        vo.setVirtual(true);
        return vo;
    }
}
