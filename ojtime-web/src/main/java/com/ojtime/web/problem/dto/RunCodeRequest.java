package com.ojtime.web.problem.dto;

import lombok.Data;

/**
 * 自测运行请求体（阶段59）：在题目页 IDE 里对代码做一次「给定输入跑一次」的自测。
 *
 * <p>不落库、不计分、不算提交。</p>
 */
@Data
public class RunCodeRequest {

    /** 语言标识：cpp / python / java，默认 cpp（与正式提交一致） */
    private String language = "cpp";

    /** 待自测的源代码全文（必填） */
    private String code;

    /** 标准输入内容（可空 = 无输入） */
    private String input;

    /**
     * C++ 编译标准（仅对 language=cpp 生效），如 {@code c++17}。
     * 为空时用后台默认（{@code judge.cpp.defaultStd}）；取值必须在后台允许集合
     * （{@code judge.cpp.allowedStds}）内，否则 400。与正式提交口径一致。
     */
    private String cppStd;

    /**
     * C++ 编译标准的<b>别名</b>（与正式提交 {@code SubmitRequest.std} 字段名对齐，
     * 方便 IDE 复用提交请求形状）。
     * 生效值：{@code cppStd} 优先，为空时取 {@link #std}（见 {@link #effectiveCppStd()}）。
     */
    private String std;

    /**
     * C++ 是否开启 {@code -O2}（仅对 language=cpp 生效）。
     * 缺省（null）时用后台默认（{@code judge.cpp.defaultOptimize}）。与正式提交口径一致。
     */
    private Boolean optimize;

    /** 可选：比赛/作业上下文 id，用于服务端校验比赛语言限制。 */
    private Long contestId;

    /** 生效的 C++ 编译标准：{@code cppStd} 优先，为空时回退到别名 {@link #std}。 */
    public String effectiveCppStd() {
        return (cppStd != null && !cppStd.isBlank()) ? cppStd : std;
    }
}
