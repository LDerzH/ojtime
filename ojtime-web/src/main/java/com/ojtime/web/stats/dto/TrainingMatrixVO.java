package com.ojtime.web.stats.dto;

import lombok.Data;

import java.util.List;
import java.util.Map;

/**
 * 训练完成矩阵（GET /api/stats/clazz/{clazzId}/training/{trainingId}）。
 *
 * <p>{@code cells} 为「学生 id → 题目 id → 单元格」的两层映射；缺键表示未做。</p>
 */
@Data
public class TrainingMatrixVO {

    private List<StudentBriefVO> students;

    private List<ProblemBriefVO> problems;

    /** cells[studentId][problemId] = {solved, attempts} */
    private Map<Long, Map<Long, MatrixCellVO>> cells;
}
