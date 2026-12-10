package com.ojtime.judge;

import com.ojtime.judge.model.JudgeRequest;
import com.ojtime.judge.model.JudgeResult;
import com.ojtime.judge.model.RunRequest;
import com.ojtime.judge.model.RunResult;

/**
 * 判题服务入口接口。
 *
 * <p>调用方（web / judge-server）只需构造 {@link JudgeRequest} 并调用
 * {@link #judge(JudgeRequest)}，无需感知 isolate 沙箱细节。</p>
 */
public interface JudgeService {

    /**
     * 判一道题。
     *
     * @param req 判题请求（源码 + 测试数据目录 + 限制）
     * @return 判题结果（含整题状态、得分、逐点明细）
     */
    JudgeResult judge(JudgeRequest req);

    /**
     * 判一道题，使用指定沙箱编号（并发判题时每个 worker 用独立 boxId）。
     *
     * @param req   判题请求
     * @param boxId isolate 沙箱编号（决定使用哪一组编译箱/运行箱）
     * @return 判题结果
     */
    JudgeResult judge(JudgeRequest req, int boxId);

    /**
     * 编译验证 checker 源码（SPJ checker 上传时预检用）。
     *
     * <p>在独立 isolate 沙箱内用 g++ 编译，返回 {@code null} 表示编译通过；
     * 否则返回编译错误信息（可直接回传给调用方）。</p>
     *
     * @param sourceCode checker 源码完整文本
     * @return 编译错误信息，null 表示编译通过
     */
    String verifyCheckerCompile(String sourceCode);

    /**
     * 自测运行一次代码（阶段59）：编译（编译型语言）+ 用给定 stdin 运行，
     * 原样取回 stdout/stderr，<b>不做 diff/checker 比对、不落库</b>。
     *
     * <p>复用与正式判题同一套 isolate 沙箱与语言/编译配置，仅并发箱位不同。</p>
     *
     * @param req   自测请求（语言/源码/输入 + 资源限制）
     * @param boxId isolate box 并发槽位（须与正式判题调度器的 boxId=0 错开）
     * @return 运行结果（含 stdout/stderr 与状态）
     */
    RunResult run(RunRequest req, int boxId);
}
