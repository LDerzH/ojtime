package com.ojtime.judge.answer;

import com.ojtime.judge.checker.DiffChecker;
import com.ojtime.judge.enums.JudgeStatus;
import com.ojtime.judge.model.CaseResult;
import com.ojtime.judge.model.JudgeResult;
import com.ojtime.judge.score.CaseScoreAllocator;
import com.ojtime.judge.score.SubtaskConfig;
import com.ojtime.judge.score.SubtaskScorer;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 提交答案题（answer）判分。纯 Java、零外部依赖。
 *
 * <p>与客观题（{@code ObjectiveJudge}）同属「结构化/文本判分」而非「编译运行判分」：
 * 学生提交的是一段<b>文本答案</b>（不编译、不运行），本题把该文本当作「程序输出」，
 * 与该题各 testcase 的 {@code .out}（标准答案）逐 case 比对，复用 {@link DiffChecker}
 * 的 trim 归一化口径（忽略行首尾空白与文件末尾空行）。</p>
 *
 * <p>判分规则：</p>
 * <ul>
 *   <li>逐 case 比对：一致 → 该 case AC，否则 WA。</li>
 *   <li>得分 = Σ 通过的 case 满分（按测试点给分，与普通题一致）；
 *       满分来自显式设置或按题目总分平均分配（余数给后点）。全部通过 → AC，否则 WA。</li>
 *   <li><b>单答案</b>：整个答案文本作为「输出」与<b>每个</b> case 的标准答案比对。</li>
 *   <li><b>多答案文件</b>（阶段64）：学生可提交多个候选文件，对每个 case，
 *       <b>只要有一个</b>答案文件的内容与该 case 的标准答案一致，即该 case AC
 *       （即「提交多个答案文件，命中其一即可」）。单答案可视为「只含一个文件」的特例，
 *       因此多文件语义完全兼容原有单文本行为。</li>
 *   <li>无标准答案（expected 为空）→ 抛 {@link IllegalArgumentException}，由调用方按题目配置问题处理。</li>
 * </ul>
 *
 * <p>调用方（web 侧 {@code JudgeDispatcher}）负责读取测试数据目录下的 {@code N.out}
 * 文件并按序号升序传入；本类不触碰文件系统。</p>
 */
public final class AnswerJudge {

    private AnswerJudge() {
    }

    /**
     * 判一道提交答案题（默认 trim 模式 DiffChecker）。
     *
     * @param expectedOutputs 各 testcase 的标准答案（按序号升序），不可为空
     * @param answer          学生提交的答案文本（整体作为「输出」）
     * @return 判题结果（整题状态、比例得分、逐 case 明细）
     * @throws IllegalArgumentException 标准答案为空（题目未配置测试数据）
     */
    public static JudgeResult judge(List<String> expectedOutputs, String answer) {
        return judge(expectedOutputs, answer, new DiffChecker());
    }

    /**
     * 判一道提交答案题（单答案文本）。
     *
     * @param expectedOutputs 各 testcase 的标准答案（按序号升序），不可为空
     * @param answer          学生提交的答案文本（整体作为「输出」）
     * @param checker         输出比对器（null 时用默认 trim 模式）
     * @return 判题结果
     * @throws IllegalArgumentException 标准答案为空
     */
    public static JudgeResult judge(List<String> expectedOutputs, String answer, DiffChecker checker) {
        return judgeFiles(expectedOutputs,
                List.of(answer == null ? "" : answer), checker);
    }

    /**
     * 判一道提交答案题（默认 trim 模式）——多答案文件。
     *
     * @param expectedOutputs 各 testcase 的标准答案（按序号升序），不可为空
     * @param answers         学生提交的多个答案文件内容（每个元素是一个文件的内容）
     * @return 判题结果
     * @throws IllegalArgumentException 标准答案为空
     */
    public static JudgeResult judgeFiles(List<String> expectedOutputs, List<String> answers) {
        return judgeFiles(expectedOutputs, answers, new DiffChecker());
    }

    /**
     * 判一道提交答案题——多答案文件。
     *
     * <p>对每个 case：只要存在<b>某个</b>答案文件与标准答案一致即该 case AC。
     * 无答案文件（null / 空列表）时当作单个空答案比对，与旧行为一致。</p>
     *
     * @param expectedOutputs 各 testcase 的标准答案（按序号升序），不可为空
     * @param answers         学生提交的多个答案文件内容（可空；空时按单个空答案处理）
     * @param checker         输出比对器（null 时用默认 trim 模式）
     * @return 判题结果
     * @throws IllegalArgumentException 标准答案为空
     */
    public static JudgeResult judgeFiles(List<String> expectedOutputs, List<String> answers, DiffChecker checker) {
        return judgeFiles(expectedOutputs, answers, checker, null, 100);
    }

    /**
     * 判一道提交答案题——多答案文件（按测试点给分）。
     *
     * <p>对每个 case：只要存在<b>某个</b>答案文件与标准答案一致即该 case AC。
     * 无答案文件（null / 空列表）时当作单个空答案比对，与旧行为一致。</p>
     *
     * @param expectedOutputs 各 testcase 的标准答案（按序号升序），不可为空
     * @param answers         学生提交的多个答案文件内容（可空；空时按单个空答案处理）
     * @param checker         输出比对器（null 时用默认 trim 模式）
     * @param caseScores      显式设置的每点满分（长度须等于 case 数，否则回退按总分分配）
     * @param totalScore      题目总分（默认规则下用于分配各点分数）
     * @return 判题结果（整题状态、Σ 得分、逐 case 明细含得分/满分）
     * @throws IllegalArgumentException 标准答案为空
     */
    public static JudgeResult judgeFiles(List<String> expectedOutputs, List<String> answers, DiffChecker checker,
                                         List<Integer> caseScores, int totalScore) {
        return judgeFiles(expectedOutputs, answers, checker, caseScores, totalScore, null);
    }

    /**
     * 判一道提交答案题——多答案文件（按测试点给分 + 可选子任务分组计分，阶段66）。
     *
     * @param expectedOutputs 各 testcase 的标准答案（按序号升序），不可为空
     * @param answers         学生提交的多个答案文件内容（可空；空时按单个空答案处理）
     * @param checker         输出比对器（null 时用默认 trim 模式）
     * @param caseScores      显式设置的每点满分（长度须等于 case 数，否则回退按总分分配）
     * @param totalScore      题目总分（默认规则下用于分配各点分数）
     * @param subtasks        子任务配置（可空；非空时题目得分 = Σ 各已计分子任务得分）
     * @return 判题结果
     * @throws IllegalArgumentException 标准答案为空
     */
    public static JudgeResult judgeFiles(List<String> expectedOutputs, List<String> answers, DiffChecker checker,
                                         List<Integer> caseScores, int totalScore,
                                         List<SubtaskConfig> subtasks) {
        if (expectedOutputs == null || expectedOutputs.isEmpty()) {
            throw new IllegalArgumentException("标准答案不能为空（题目未配置测试数据）");
        }
        DiffChecker cmp = checker == null ? new DiffChecker() : checker;
        List<String> files = normalizeAnswers(answers);
        boolean multi = files.size() > 1;

        int total = expectedOutputs.size();
        int[] fullScores = CaseScoreAllocator.resolve(caseScores, totalScore, total);
        int pass = 0;
        int earned = 0;
        int maxTotal = 0;
        List<CaseResult> cases = new ArrayList<>(total);
        int idx = 1;
        for (String expected : expectedOutputs) {
            int hit = -1;
            for (int i = 0; i < files.size(); i++) {
                if (cmp.compare(expected, files.get(i))) {
                    hit = i;
                    break;
                }
            }
            boolean ok = hit >= 0;
            int full = fullScores[idx - 1];
            int got = ok ? full : 0;
            if (ok) {
                pass++;
            }
            String message = ok
                    ? (multi ? "答案正确（命中第 " + (hit + 1) + " 个答案文件）" : "答案正确")
                    : "答案不匹配";
            CaseResult cr = new CaseResult(idx, ok ? JudgeStatus.AC : JudgeStatus.WA, 0, 0, message);
            cr.setMaxScore(full);
            cr.setScore(got);
            cases.add(cr);
            earned += got;
            maxTotal += full;
            idx++;
        }

        JudgeStatus status = pass == total ? JudgeStatus.AC : JudgeStatus.WA;
        if (subtasks != null && !subtasks.isEmpty()) {
            Map<Integer, Integer> earnedByCase = new HashMap<>();
            Map<Integer, String> caseSubtask = new HashMap<>();
            for (SubtaskConfig s : subtasks) {
                if (s.getId() == null) {
                    continue;
                }
                for (Integer ci : s.caseIndices()) {
                    caseSubtask.putIfAbsent(ci, s.getId());
                }
            }
            for (CaseResult c : cases) {
                earnedByCase.put(c.getCaseIdx(), c.getScore());
                c.setSubtaskId(caseSubtask.get(c.getCaseIdx()));
            }
            List<SubtaskScorer.SubtaskScore> scores = SubtaskScorer.compute(subtasks, earnedByCase);
            int subScore = 0;
            int subMax = 0;
            for (SubtaskScorer.SubtaskScore s : scores) {
                subScore += s.getScore();
                subMax += s.getMaxScore();
            }
            JudgeResult result = new JudgeResult(status, subScore, 0, 0, null, cases);
            result.setMaxScore(subMax);
            result.setSubtaskResults(scores);
            return result;
        }
        JudgeResult result = new JudgeResult(status, earned, 0, 0, null, cases);
        result.setMaxScore(maxTotal);
        return result;
    }

    /**
     * 归一答案文件列表：null / 空 → 单个空串（与旧单答案行为一致）；元素 null → 空串。
     */
    private static List<String> normalizeAnswers(List<String> answers) {
        if (answers == null || answers.isEmpty()) {
            return List.of("");
        }
        List<String> files = new ArrayList<>(answers.size());
        for (String a : answers) {
            files.add(a == null ? "" : a);
        }
        return files;
    }
}
