package com.ojtime.web.problem;

import lombok.Data;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 题目题面 VO（对前端暴露的题面信息，含标签名）。
 */
@Data
public class ProblemVO {

    private Long id;

    /** 展示编号，如 1000 */
    private String pid;

    private String title;

    private Integer difficulty;

    /** 时限毫秒 */
    private Integer timeMs;

    /** 内存限制 KB */
    private Integer memoryKb;

    /** 题目类型：normal / spj / objective */
    private String type;

    /** 题目总分（默认 100） */
    private Integer totalScore;

    /** 题面 markdown */
    private String content;

    /** 是否已配置测试数据（false = 暂无评测数据，前端题面区显眼提示） */
    private Boolean hasData;

    /** 客观题标准答案 JSON（仅教师/管理员可见，学生题面不应下发） */
    private String objectiveAnswers;

    /** 是否公开 */
    private Boolean isPublic;

    /** 创建者用户 id */
    private Long ownerId;

    /** 所属校区 id（多校区 R7：前端据此判定 problem.edit.campus 是否可写本题） */
    private Long campusId;

    /** 标签名列表 */
    private List<String> tags = new ArrayList<>();

    private OffsetDateTime createdAt;

    private OffsetDateTime updatedAt;

    /**
     * 当前登录用户在该题的提交状态：
     * {@code "AC"}（已通过） / 最高分数字符串（如 "80"） / {@code null}（无提交或未登录）。
     */
    private String myStatus;

    /**
     * 是否处于 OI 赛制「赛中盲测」（2026-10-22）。
     *
     * <p>true 时：myStatus 为 null、tags 为空，前端应隐藏状态标签、
     * 锁定题解/讨论、并在提交后不提示判题结果。</p>
     *
     * <p>由服务端自主判定（题目在未结束的 OI 比赛里 + 当前用户非 staff），
     * <b>不依赖前端 URL 参数</b>，学生直接访问 /problems/{pid} 也无法绕过。</p>
     */
    private Boolean blind;

    /** 防AI蜜罐提示文本（追加在题面末尾；null/空 = 不显示） */
    private String antiAiHint;
}
