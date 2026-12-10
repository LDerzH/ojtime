package com.ojtime.web.problem.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 题目反向引用聚合 VO：该题被哪些比赛 / 题单 / 训练节点引用。
 *
 * <p>三类引用相互独立，任一类别查不到即为空列表（不报错）。只读接口，不改任何数据。</p>
 */
@Data
public class ProblemReferenceVO {
    /** 比赛 / 作业引用（contest） */
    private List<ProblemContestRefVO> contests = new ArrayList<>();
    /** 训练题单引用（training） */
    private List<ProblemTrainingRefVO> trainings = new ArrayList<>();
    /** 训练计划节点引用（train_node + 所属 train_plan） */
    private List<ProblemTrainNodeRefVO> trainNodes = new ArrayList<>();
}
