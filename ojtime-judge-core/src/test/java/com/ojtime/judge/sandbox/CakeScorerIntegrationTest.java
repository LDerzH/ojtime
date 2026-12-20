package com.ojtime.judge.sandbox;

import com.ojtime.judge.enums.JudgeStatus;
import com.ojtime.judge.model.JudgeRequest;
import com.ojtime.judge.model.JudgeResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 用真实 APIO2026B 蛋糕题数据验证 scorer 判题完整流程。
 *
 * <p>素材来源：/tmp/cake_real/cake/
 * - cake_grader.cpp（交互库）
 * - cake.h（头文件）
 * - e_cake.cpp（评分器）
 * - cake2.in / cake2.ans（测试点）
 * - sol2.cpp（已知满分选手解）
 */
@Timeout(180)
class CakeScorerIntegrationTest {

    private static final String CAKE_DIR = "/tmp/cake_real/cake";

    private final IsolateSandbox sandbox = IntegrationSandbox.create();

    @TempDir
    Path tmp;

    @Test
    void cake2正确解应满分() throws Exception {
        // 跳过：如果 cake 素材不存在
        if (!Files.isDirectory(Path.of(CAKE_DIR))) {
            return;
        }

        JudgeResult r = judgeCake("sol2.cpp", List.of(2));
        assertEquals(JudgeStatus.AC, r.getStatus(),
                "期望 AC，实际 " + r.getStatus() + " msg=" + r.getCompilerMessage());
        assertEquals(100, r.getScore(), "总分应为 100（满分）");
        assertEquals(1, r.getCases().size());
        assertEquals(100, r.getCases().get(0).getScore(), "测试点应满分");
    }

    @Test
    void cake2错误解应0分() throws Exception {
        if (!Files.isDirectory(Path.of(CAKE_DIR))) {
            return;
        }

        // 错误解：find_tastiness 直接返回 0
        String wrongSol = "#include <bits/stdc++.h>\n"
                + "#include \"cake.h\"\n"
                + "using namespace std;\n"
                + "vector<int> bake_cakes(int N, int W, int K) { return {1,2,3}; }\n"
                + "int find_tastiness(int m, int W, int K) { return 0; }\n";

        JudgeResult r = judgeWithSource(wrongSol, List.of(2));
        assertEquals(0, r.getScore(), "错误解应为 0 分");
        assertEquals(JudgeStatus.WA, r.getStatus(),
                "0 分整体状态应为 WA，实际 " + r.getStatus());
    }

    @Test
    void 多测试点按配置给分() throws Exception {
        if (!Files.isDirectory(Path.of(CAKE_DIR))) {
            return;
        }

        // 用 cake2 和 cake3 两个测试点，各 50 分，总分 100
        // sol2 是针对 cake2 的解，对 cake3 可能不对 → 验证部分分逻辑
        JudgeResult r = judgeCake("sol2.cpp", List.of(2, 3));
        assertEquals(100, r.getMaxScore(), "满分应为 100");
        assertEquals(2, r.getCases().size(), "应有 2 个测试点");
        // 第一个点（cake2）应满分，第二个点（cake3）可能 0 分
        // 至少总分应该在 0~100 之间，且各点分数加起来等于总分
        int sum = 0;
        for (var c : r.getCases()) {
            assertTrue(c.getScore() >= 0 && c.getScore() <= c.getMaxScore(),
                    "测试点 " + c.getCaseIdx() + " 得分 " + c.getScore() + " 应在 0~" + c.getMaxScore());
            sum += c.getScore();
        }
        assertEquals(sum, r.getScore(), "各点得分之和应等于总分");
    }

    // ---- 辅助 ----

    private JudgeResult judgeCake(String solFile, List<Integer> caseNums) throws Exception {
        Path cakeDir = Path.of(CAKE_DIR);
        String solSource = Files.readString(cakeDir.resolve(solFile), StandardCharsets.UTF_8);
        return judgeWithSource(solSource, caseNums);
    }

    private JudgeResult judgeWithSource(String solSource, List<Integer> caseNums) throws Exception {
        Path cakeDir = Path.of(CAKE_DIR);

        // grader 目录
        Path graderDir = Files.createTempDirectory(tmp, "grader-");
        Files.copy(cakeDir.resolve("cake_grader.cpp"), graderDir.resolve("cake_grader.cpp"));
        Files.copy(cakeDir.resolve("cake.h"), graderDir.resolve("cake.h"));

        // scorer 文件
        Path scorerPath = tmp.resolve("scorer_e_cake.cpp");
        Files.copy(cakeDir.resolve("e_cake.cpp"), scorerPath);

        // 测试数据目录
        Path dataDir = Files.createTempDirectory(tmp, "cases-");
        for (int n : caseNums) {
            Files.copy(cakeDir.resolve("cake" + n + ".in"), dataDir.resolve(n + ".in"));
            Files.copy(cakeDir.resolve("cake" + n + ".ans"), dataDir.resolve(n + ".out"));
        }

        JudgeRequest req = new JudgeRequest("cpp", solSource, dataDir, 3000, 262144, "scorer", null);
        req.setGraderPath(graderDir.resolve("cake_grader.cpp"));
        req.setGraderHeaderDir(graderDir);
        req.setScorerPath(scorerPath);
        req.setTotalScore(100);
        return sandbox.judge(req);
    }
}
