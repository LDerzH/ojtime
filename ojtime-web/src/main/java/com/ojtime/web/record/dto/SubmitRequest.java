package com.ojtime.web.record.dto;

import lombok.Data;

import java.util.List;

/**
 * 提交代码请求体。
 *
 * <p>通过 problemId 定位题目；language 支持 cpp / python / java（阶段 6 起）。</p>
 */
@Data
public class SubmitRequest {

    /** 题目内部 id */
    private Long problemId;

    /** 比赛/作业 id（可选，提交归属比赛） */
    private Long contestId;

    /** 语言标识：cpp / python / java，默认 cpp；
     *  客观题固定 '_'（服务端强制），提交答案题固定 'answer'。 */
    private String language = "cpp";

    /** 提交的源代码全文 */
    private String code;

    /**
     * 提交答案题（answer）的多文件答案（阶段64，可选）。
     *
     * <p>非空时以多文件方式提交：判题对每个测试点「命中任一文件即 AC」。
     * 为空时回退到旧的单文本提交（用 {@link #code}）。其它题型忽略此字段。</p>
     */
    private List<AnswerFileDto> files;

    /**
     * C++ 编译标准（仅对 language=cpp 生效），如 {@code c++17}。
     * 为空时用后台默认（{@code judge.cpp.defaultStd}）；取值必须在后台允许集合
     * （{@code judge.cpp.allowedStds}）内，否则 400。
     */
    private String std;

    /**
     * C++ 是否开启 {@code -O2}（仅对 language=cpp 生效）。
     * 缺省（null）时用后台默认（{@code judge.cpp.defaultOptimize}）。
     */
    private Boolean optimize;

    /**
     * 比赛模式提交标记（备赛状态）：true 时判题器将测试数据重命名为 <pid>.in / <pid>.out
     * 以匹配代码中的 freopen。由后端根据用户状态设置，前端一般不需传。
     */
    private Boolean contestMode;
}
