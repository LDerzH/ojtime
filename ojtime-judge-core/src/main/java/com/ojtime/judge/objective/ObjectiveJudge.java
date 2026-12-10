package com.ojtime.judge.objective;

import com.ojtime.judge.enums.JudgeStatus;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 客观题（objective）判分。对齐 Hydro {@code hydrojudge/src/judge/objective.ts}，
 * 纯 Java、零外部依赖，只做「学生答案 vs 标准答案」的结构化比对与计分。
 *
 * <p>YAML / JSON 解析由调用方（web 侧，有依赖）完成，本类只接收结构化 map：</p>
 * <ul>
 *   <li>学生答案：{@code Map<String,Object>}，题号 → 标量（单选/填空/下拉/多行文本）或
 *       {@code List<String>}（多选）。</li>
 *   <li>标准答案：{@code Map<String,AnswerDef>}，题号 → (标准答案, 分值)。</li>
 * </ul>
 *
 * <p>判分规则（五种控件统一按「标量 or 数组」二分类，与 Hydro 完全一致）：</p>
 * <ul>
 *   <li>单选 / 填空 / 下拉 / 多行文本：学生答案 {@code trim} 后字符串相等 → 得该题分值，否则 0。</li>
 *   <li>多选：标准答案为数组，用 Set 比对（顺序无关）——全对得满分；
 *       部分对（无错选、但少选）得 {@code floor(分值/2)}；有错选得 0。</li>
 *   <li>学生未作答（缺题号 / 空串）→ 该题 0 分。</li>
 *   <li>总分 = 各题得分累加；全部答对（总分 == 满分）→ AC，否则 WA。</li>
 * </ul>
 */
public final class ObjectiveJudge {

    private ObjectiveJudge() {
    }

    /** 一道题的标准答案定义：标准答案（String 标量 或 List&lt;String&gt; 数组）+ 分值。 */
    public static final class AnswerDef {
        private final Object stdAnswer;
        private final double score;

        public AnswerDef(Object stdAnswer, double score) {
            this.stdAnswer = stdAnswer;
            this.score = score;
        }

        public Object getStdAnswer() {
            return stdAnswer;
        }

        public double getScore() {
            return score;
        }
    }

    /** 单题判分明细。 */
    public static final class QuestionResult {
        private final String questionId;
        private final JudgeStatus status;
        private final double score;
        private final String message;

        public QuestionResult(String questionId, JudgeStatus status, double score, String message) {
            this.questionId = questionId;
            this.status = status;
            this.score = score;
            this.message = message;
        }

        public String getQuestionId() {
            return questionId;
        }

        /** 单题状态：AC / WA。 */
        public JudgeStatus getStatus() {
            return status;
        }

        /** 该题实得分数（多选部分对为 floor(分值/2)）。 */
        public double getScore() {
            return score;
        }

        /** 判分说明：Correct / Partially Correct / Incorrect / No answer。 */
        public String getMessage() {
            return message;
        }
    }

    /** 整题判分结果。 */
    public static final class Result {
        private final JudgeStatus status;
        private final double score;
        private final List<QuestionResult> questions;

        public Result(JudgeStatus status, double score, List<QuestionResult> questions) {
            this.status = status;
            this.score = score;
            this.questions = questions == null ? new ArrayList<>() : questions;
        }

        /** 整题状态：全部答对 AC，否则 WA。 */
        public JudgeStatus getStatus() {
            return status;
        }

        /** 累计得分（各题得分之和，可能为小数）。 */
        public double getScore() {
            return score;
        }

        /** 逐题判分明细（按标准答案定义顺序）。 */
        public List<QuestionResult> getQuestions() {
            return questions;
        }

        /** 是否满分（AC）。 */
        public boolean isAccepted() {
            return status == JudgeStatus.AC;
        }
    }

    /**
     * 判一道客观题。
     *
     * @param userAnswer  学生答案：题号 → 标量或 List
     * @param stdAnswers  标准答案：题号 → (标准答案, 分值)
     * @return 判分结果（状态、累计分、逐题明细）
     */
    public static Result judge(Map<String, Object> userAnswer, Map<String, AnswerDef> stdAnswers) {
        if (stdAnswers == null || stdAnswers.isEmpty()) {
            throw new IllegalArgumentException("标准答案不能为空");
        }
        Map<String, Object> user = userAnswer == null ? Map.of() : userAnswer;

        double total = 0;
        JudgeStatus worst = JudgeStatus.AC;
        List<QuestionResult> questions = new ArrayList<>(stdAnswers.size());

        for (Map.Entry<String, AnswerDef> e : stdAnswers.entrySet()) {
            String qid = e.getKey();
            AnswerDef def = e.getValue();
            QuestionResult qr = judgeOne(qid, user.get(qid), def.getStdAnswer(), def.getScore());
            total += qr.getScore();
            if (qr.getStatus() != JudgeStatus.AC) {
                worst = JudgeStatus.WA;
            }
            questions.add(qr);
        }
        return new Result(worst, total, questions);
    }

    /** 判单题。 */
    private static QuestionResult judgeOne(String qid, Object usr, Object stdAns, double fullScore) {
        // 未作答：缺题号 / null / 空串（对齐 Hydro `if (!answers[key])`）
        if (usr == null || (usr instanceof String s && s.isEmpty())) {
            return new QuestionResult(qid, JudgeStatus.WA, 0, "No answer");
        }

        if (stdAns instanceof List<?> list) {
            // 多选：Set 比对（顺序无关）
            Set<String> stdSet = new LinkedHashSet<>();
            for (Object o : list) {
                stdSet.add(String.valueOf(o));
            }
            Set<String> ans = new LinkedHashSet<>();
            if (usr instanceof List<?> ul) {
                for (Object o : ul) {
                    ans.add(String.valueOf(o));
                }
            } else {
                ans.add(String.valueOf(usr));
            }
            if (ans.size() == stdSet.size() && stdSet.containsAll(ans)) {
                return new QuestionResult(qid, JudgeStatus.AC, fullScore, "Correct");
            } else if (!ans.isEmpty() && stdSet.containsAll(ans)) {
                return new QuestionResult(qid, JudgeStatus.WA, Math.floor(fullScore / 2), "Partially Correct");
            } else {
                return new QuestionResult(qid, JudgeStatus.WA, 0, "Incorrect");
            }
        }

        // 单选 / 填空 / 下拉 / 多行文本：学生答案 trim 后字符串相等
        String usrStr = String.valueOf(usr).trim();
        String stdStr = stdAns == null ? "" : String.valueOf(stdAns);
        if (stdStr.equals(usrStr)) {
            return new QuestionResult(qid, JudgeStatus.AC, fullScore, "Correct");
        }
        return new QuestionResult(qid, JudgeStatus.WA, 0, "Incorrect");
    }
}
