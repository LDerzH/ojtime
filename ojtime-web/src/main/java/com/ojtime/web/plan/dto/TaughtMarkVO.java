package com.ojtime.web.plan.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/** 上课勾选结果（含触发下游开放的统计，便于前端提示「本次让 N 名学生开放了 M 个知识点」）。 */
@Data
public class TaughtMarkVO {

    private Long classId;

    private String className;

    /** 本次 upsert 的知识点数。 */
    private int upserted;

    /** replace=true 时删除的旧记录数。 */
    private int replacedDeleted;

    /** 参与开放检查的学生数（全班 role=0 成员）。 */
    private int studentsChecked;

    /** 开放检查实际产生 unlearned → learning 的格子数。 */
    private int openedCells;

    /** 逐学生开放明细（最多回传全部，班额几十人）。 */
    private List<OpenedByStudent> opened = new ArrayList<>();

    /** 某学生本次被自动开放的知识点。 */
    @Data
    public static class OpenedByStudent {

        private Long studentId;

        private String username;

        private String realname;

        private List<Long> kpIds;

        public OpenedByStudent() {
        }

        public OpenedByStudent(Long studentId, List<Long> kpIds) {
            this.studentId = studentId;
            this.kpIds = kpIds;
        }
    }
}
