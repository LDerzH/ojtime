package com.ojtime.web.plan.exception;

import java.util.List;

/**
 * 知识点前置关系成环异常。
 *
 * <p>单独成型是为了让全局异常处理能把「环上的知识点名称链路」放进
 * {@code ApiResult.data}（方案 §3.3 ④ 要求错误响应里直接给出环路径），
 * 而不是只给一句文案让教练自己找。</p>
 */
public class KpCycleException extends IllegalArgumentException {

    private final List<String> cycle;

    public KpCycleException(String message, List<String> cycle) {
        super(message);
        this.cycle = cycle;
    }

    /** 环上知识点名称链（首尾同名，如 [A, B, A]）。 */
    public List<String> getCycle() {
        return cycle;
    }
}
