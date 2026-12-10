package com.ojtime.web.problem;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.contest.entity.Contest;
import com.ojtime.web.contest.entity.ContestProblem;
import com.ojtime.web.contest.mapper.ContestMapper;
import com.ojtime.web.contest.mapper.ContestProblemMapper;
import com.ojtime.web.problem.dto.ProblemContestRefVO;
import com.ojtime.web.problem.dto.ProblemReferenceVO;
import com.ojtime.web.problem.dto.ProblemTrainNodeRefVO;
import com.ojtime.web.problem.dto.ProblemTrainingRefVO;
import com.ojtime.web.train.entity.TrainNode;
import com.ojtime.web.train.entity.TrainNodeProblem;
import com.ojtime.web.train.entity.TrainPlan;
import com.ojtime.web.train.mapper.TrainNodeMapper;
import com.ojtime.web.train.mapper.TrainNodeProblemMapper;
import com.ojtime.web.train.mapper.TrainPlanMapper;
import com.ojtime.web.training.entity.Training;
import com.ojtime.web.training.entity.TrainingProblem;
import com.ojtime.web.training.mapper.TrainingMapper;
import com.ojtime.web.training.mapper.TrainingProblemMapper;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 题目反向引用服务（信息架构重构 B 批）：只读查询某题被哪些比赛 / 题单 / 训练节点引用。
 *
 * <p>数据全部来自现成三张关联表（contest_problem / training_problem / train_node_problem），
 * 不写 SQL join、不建表、不改实体；关联标题用 selectBatchIds 批量补全，避免 N+1。
 * 权限沿用 {@code problem.create}（与题目 360 档案一致）。</p>
 */
@Service
public class ProblemReferenceService {

    private final ContestProblemMapper contestProblemMapper;
    private final ContestMapper contestMapper;
    private final TrainingProblemMapper trainingProblemMapper;
    private final TrainingMapper trainingMapper;
    private final TrainNodeProblemMapper trainNodeProblemMapper;
    private final TrainNodeMapper trainNodeMapper;
    private final TrainPlanMapper trainPlanMapper;

    public ProblemReferenceService(ContestProblemMapper contestProblemMapper,
                                   ContestMapper contestMapper,
                                   TrainingProblemMapper trainingProblemMapper,
                                   TrainingMapper trainingMapper,
                                   TrainNodeProblemMapper trainNodeProblemMapper,
                                   TrainNodeMapper trainNodeMapper,
                                   TrainPlanMapper trainPlanMapper) {
        this.contestProblemMapper = contestProblemMapper;
        this.contestMapper = contestMapper;
        this.trainingProblemMapper = trainingProblemMapper;
        this.trainingMapper = trainingMapper;
        this.trainNodeProblemMapper = trainNodeProblemMapper;
        this.trainNodeMapper = trainNodeMapper;
        this.trainPlanMapper = trainPlanMapper;
    }

    /** 查询题目的全部反向引用；任何一类无数据都返回空列表，不抛异常。 */
    public ProblemReferenceVO references(Long problemId) {
        PermissionService.requireAny(PermKeys.PROBLEM_CREATE);
        ProblemReferenceVO vo = new ProblemReferenceVO();
        if (problemId == null || problemId <= 0) {
            return vo;
        }
        vo.setContests(loadContests(problemId));
        vo.setTrainings(loadTrainings(problemId));
        vo.setTrainNodes(loadTrainNodes(problemId));
        return vo;
    }

    private List<ProblemContestRefVO> loadContests(Long problemId) {
        List<ContestProblem> rels = contestProblemMapper.selectList(
                new LambdaQueryWrapper<ContestProblem>().eq(ContestProblem::getProblemId, problemId));
        Set<Long> ids = rels.stream()
                .map(ContestProblem::getContestId)
                .filter(Objects::nonNull)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        List<ProblemContestRefVO> out = new ArrayList<>();
        if (ids.isEmpty()) {
            return out;
        }
        for (Contest c : contestMapper.selectBatchIds(ids)) {
            // 软删的比赛不展示
            if (Boolean.TRUE.equals(c.getDeleted())) {
                continue;
            }
            ProblemContestRefVO ref = new ProblemContestRefVO();
            ref.setId(c.getId());
            ref.setTitle(c.getTitle());
            out.add(ref);
        }
        return out;
    }

    private List<ProblemTrainingRefVO> loadTrainings(Long problemId) {
        List<TrainingProblem> rels = trainingProblemMapper.selectList(
                new LambdaQueryWrapper<TrainingProblem>().eq(TrainingProblem::getProblemId, problemId));
        Set<Long> ids = rels.stream()
                .map(TrainingProblem::getTrainingId)
                .filter(Objects::nonNull)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        List<ProblemTrainingRefVO> out = new ArrayList<>();
        if (ids.isEmpty()) {
            return out;
        }
        for (Training t : trainingMapper.selectBatchIds(ids)) {
            // 软删的题单不展示
            if (Boolean.TRUE.equals(t.getDeleted())) {
                continue;
            }
            ProblemTrainingRefVO ref = new ProblemTrainingRefVO();
            ref.setId(t.getId());
            ref.setTitle(t.getTitle());
            out.add(ref);
        }
        return out;
    }

    private List<ProblemTrainNodeRefVO> loadTrainNodes(Long problemId) {
        List<TrainNodeProblem> rels = trainNodeProblemMapper.selectList(
                new LambdaQueryWrapper<TrainNodeProblem>().eq(TrainNodeProblem::getProblemId, problemId));
        Set<Long> nodeIds = rels.stream()
                .map(TrainNodeProblem::getNodeId)
                .filter(Objects::nonNull)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        List<ProblemTrainNodeRefVO> out = new ArrayList<>();
        if (nodeIds.isEmpty()) {
            return out;
        }
        List<TrainNode> nodes = trainNodeMapper.selectBatchIds(nodeIds);

        // 批量补全所属训练计划标题（一次 selectBatchIds，避免 N+1）
        Set<Long> planIds = nodes.stream()
                .map(TrainNode::getPlanId)
                .filter(Objects::nonNull)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        Map<Long, TrainPlan> planMap = new HashMap<>();
        if (!planIds.isEmpty()) {
            for (TrainPlan p : trainPlanMapper.selectBatchIds(planIds)) {
                planMap.put(p.getId(), p);
            }
        }

        for (TrainNode node : nodes) {
            TrainPlan plan = node.getPlanId() == null ? null : planMap.get(node.getPlanId());
            // 计划被软删的节点不展示
            if (plan != null && Boolean.TRUE.equals(plan.getDeleted())) {
                continue;
            }
            ProblemTrainNodeRefVO ref = new ProblemTrainNodeRefVO();
            ref.setNodeId(node.getId());
            ref.setNodeTitle(node.getTitle());
            ref.setPlanId(node.getPlanId());
            ref.setPlanTitle(plan == null ? null : plan.getTitle());
            out.add(ref);
        }
        return out;
    }
}
