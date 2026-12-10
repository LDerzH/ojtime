package com.ojtime.judge;

import com.ojtime.judge.checker.DiffChecker;
import com.ojtime.judge.model.JudgeRequest;
import com.ojtime.judge.model.JudgeResult;
import com.ojtime.judge.model.RunRequest;
import com.ojtime.judge.model.RunResult;
import com.ojtime.judge.sandbox.IsolateSandbox;

/**
 * {@link JudgeService} 的默认实现：组合 IsolateSandbox + DiffChecker。
 *
 * <p>阶段 6 起支持 C++ / Python / Java 源码（语言差异封装在 judge-core 的
 * {@code language} 包），diff 文本比对；未来接入 SPJ 时在此扩展 checker 选择逻辑即可，
 * 不影响沙箱内核。</p>
 */
public class SimpleJudgeService implements JudgeService {

    private final IsolateSandbox sandbox;

    public SimpleJudgeService() {
        this.sandbox = new IsolateSandbox(new DiffChecker());
    }

    public SimpleJudgeService(IsolateSandbox sandbox) {
        this.sandbox = sandbox;
    }

    @Override
    public JudgeResult judge(JudgeRequest req) {
        return sandbox.judge(req);
    }

    @Override
    public JudgeResult judge(JudgeRequest req, int boxId) {
        return sandbox.judge(req, boxId);
    }

    @Override
    public String verifyCheckerCompile(String sourceCode) {
        return sandbox.verifyCheckerCompile(sourceCode);
    }

    @Override
    public RunResult run(RunRequest req, int boxId) {
        return sandbox.run(req, boxId);
    }
}
