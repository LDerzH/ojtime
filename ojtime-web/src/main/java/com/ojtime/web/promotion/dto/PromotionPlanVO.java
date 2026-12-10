package com.ojtime.web.promotion.dto;

import lombok.Data;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 「新的学年」升年级 预览 / 执行结果（阶段99）。
 *
 * <p>预览（GET preview）与执行（POST apply）返回同一结构；执行时 {@code applied=true}。
 * 预览可执行（{@code executable=false}）时前端禁用执行按钮。</p>
 */
@Data
public class PromotionPlanVO {

    /** 是否可执行（blockers 为空即可执行）。 */
    private boolean executable;

    /** 阻断项（存在则禁止执行）。 */
    private List<String> blockers = new ArrayList<>();

    /** 提示（不阻断执行，但需注意）。 */
    private List<String> warnings = new ArrayList<>();

    /** 每个非最高启用年级：X 人 → 升到 Y 年级。 */
    private List<GradeStepVO> gradeSteps = new ArrayList<>();

    /** 最高启用年级：毕业（清年级+清班，保留账号）。executable 时非空。 */
    private GradeStepVO graduation;

    /** 教学班改名 + 升档（旧名 → 新名）。 */
    private List<ClazzChangeVO> clazzChanges = new ArrayList<>();

    /** 最高年级教学班：软删。 */
    private List<ClazzChangeVO> clazzSoftDeletes = new ArrayList<>();

    /** 跳过项（无年级、年级未启用/无效等；教师/管理员现随其年级参与升级，不再按身份跳过）。 */
    private List<SkipVO> skipped = new ArrayList<>();

    /** 计划升级学生数（含毕业）。 */
    private int promotedStudents;

    /** 计划毕业学生数。 */
    private int graduatedStudents;

    /** 计划改名的教学班数。 */
    private int renamedClazzes;

    /** 计划软删的教学班数。 */
    private int softDeletedClazzes;

    /** 是否已执行（apply 返回 true）。 */
    private boolean applied;

    private OffsetDateTime generatedAt;

    /** 单档升年级 / 毕业项。 */
    @Data
    public static class GradeStepVO {
        private Long fromGradeId;
        private String fromName;
        /** 毕业项为 null。 */
        private Long toGradeId;
        /** 毕业项为 null。 */
        private String toName;
        /** PROMOTE=升档；GRADUATE=毕业。 */
        private String kind;
        /** 该档将处理的学生数。 */
        private int studentCount;
    }

    /** 教学班变化项。 */
    @Data
    public static class ClazzChangeVO {
        private Long clazzId;
        private String oldName;
        /** 软删项为 null。 */
        private String newName;
        private Long oldGradeId;
        /** 软删项为 null。 */
        private Long newGradeId;
        /** 是否改写了班名。 */
        private boolean renamed;
        /** 班内成员数（供参考）。 */
        private long memberCount;
    }

    /** 跳过项。 */
    @Data
    public static class SkipVO {
        /** STUDENT | CLAZZ。 */
        private String type;
        private Long refId;
        private String name;
        private String reason;
    }
}
