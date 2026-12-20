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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 函数式交互 + 外部评分器（scorer）集成测试：真实调用 isolate 沙箱，验证
 * 「选手代码 + grader 编译链接 → 逐点运行 → scorer 打分 → 部分分」完整闭环。
 *
 * <p>以「a + b」为例：头文件声明 add，grader 读 add.in 调用 add 写 add.out，
 * scorer 读 in/out/ans，按答案接近程度给分（全对=1.0，差1=0.5，否则=0）。</p>
 */
@Timeout(180)
class ScorerJudgeIntegrationTest {

    private final IsolateSandbox sandbox = IntegrationSandbox.create();

    @TempDir
    Path tmp;

    // ---- 题面素材 ----

    private static final String HEADER =
            "#ifndef ADD_H\n"
            + "#define ADD_H\n"
            + "int add(int a, int b);\n"
            + "#endif\n";

    private static final String GRADER =
            "#include <fstream>\n"
            + "#include \"add.h\"\n"
            + "using namespace std;\n"
            + "int main() {\n"
            + "    ifstream fin(\"add.in\");\n"
            + "    ofstream fout(\"add.out\");\n"
            + "    int a, b;\n"
            + "    fin >> a >> b;\n"
            + "    fout << add(a, b) << endl;\n"
            + "    return 0;\n"
            + "}\n";

    /**
     * scorer：读 argv[1]=in, argv[2]=out, argv[3]=ans，比较输出与标准答案，
     * 全对 → 1.0（写 10.0），差 1 → 0.5（写 5.0），否则 → 0（写 0.0）。
     * 结果写入 /tmp/_eval.score（第一行 msg，第二行 score×10）。
     */
    private static final String SCORER =
            "#include <fstream>\n"
            + "#include <string>\n"
            + "#include <cstdlib>\n"
            + "#include <cmath>\n"
            + "using namespace std;\n"
            + "void report(double score, const string& msg) {\n"
            + "    ofstream fout(\"/tmp/_eval.score\");\n"
            + "    fout << msg << endl;\n"
            + "    fout << (score * 10.0) << endl;\n"
            + "    exit(0);\n"
            + "}\n"
            + "int main(int argc, char* argv[]) {\n"
            + "    ifstream fin(argv[1]);\n"
            + "    ifstream fout(argv[2]);\n"
            + "    ifstream fans(argv[3]);\n"
            + "    int actual, expected;\n"
            + "    fout >> actual;\n"
            + "    fans >> expected;\n"
            + "    int diff = abs(actual - expected);\n"
            + "    if (diff == 0) report(1.0, \"perfect\");\n"
            + "    else if (diff == 1) report(0.5, \"off by 1\");\n"
            + "    else report(0.0, \"wrong\");\n"
            + "    return 0;\n"
            + "}\n";

    // ---- 选手解 ----

    private static final String AC_SOLUTION =
            "#include \"add.h\"\n"
            + "int add(int a, int b) {\n"
            + "    return a + b;\n"
            + "}\n";

    /** 差 1 的解（验证部分分） */
    private static final String PARTIAL_SOLUTION =
            "#include \"add.h\"\n"
            + "int add(int a, int b) {\n"
            + "    return a + b + 1;\n"
            + "}\n";

    /** 完全错误的解 */
    private static final String WA_SOLUTION =
            "#include \"add.h\"\n"
            + "int add(int a, int b) {\n"
            + "    return a * b;\n"
            + "}\n";

    private static final String CE_SOLUTION =
            "#include \"add.h\"\n"
            + "int add(int a, int b) {\n"
            + "    return a + b   // 缺少分号\n"
            + "}\n";

    // ---- 测试用例 ----

    @Test
    void 正确解应满分() throws Exception {
        JudgeResult r = judge(AC_SOLUTION);
        assertEquals(JudgeStatus.AC, r.getStatus(),
                "期望 AC，实际 " + r.getStatus() + " msg=" + r.getCompilerMessage());
        assertEquals(100, r.getScore(), "总分应为 100");
        assertEquals(100, r.getMaxScore(), "满分应为 100");
        assertEquals(2, r.getCases().size());
        for (var c : r.getCases()) {
            assertEquals(JudgeStatus.AC, c.getStatus(),
                    "测试点 " + c.getCaseIdx() + " 期望 AC");
            assertEquals(c.getMaxScore(), c.getScore(),
                    "测试点 " + c.getCaseIdx() + " 应满分");
        }
    }

    @Test
    void 差1解应得部分分() throws Exception {
        JudgeResult r = judge(PARTIAL_SOLUTION);
        // 部分分：每点 50% 分，两个测试点各 50 → 总分 50
        assertEquals(50, r.getScore(), "部分分总分应为 50（每点一半分）");
        assertEquals(100, r.getMaxScore(), "满分应为 100");
        assertEquals(2, r.getCases().size());
        for (var c : r.getCases()) {
            assertEquals(c.getMaxScore() / 2, c.getScore(),
                    "测试点 " + c.getCaseIdx() + " 应得一半分");
            assertTrue(c.getMaxScore() > 0, "每点满分应大于 0");
        }
    }

    @Test
    void 错误解应0分() throws Exception {
        JudgeResult r = judge(WA_SOLUTION);
        assertEquals(0, r.getScore(), "错误解应为 0 分");
        assertEquals(100, r.getMaxScore(), "满分应为 100");
        assertEquals(JudgeStatus.WA, r.getStatus(),
                "0 分整体状态应为 WA");
    }

    @Test
    void 编译错误应判CE() throws Exception {
        JudgeResult r = judge(CE_SOLUTION);
        assertEquals(JudgeStatus.CE, r.getStatus(),
                "期望 CE，实际 " + r.getStatus() + " msg=" + r.getCompilerMessage());
        assertNotNull(r.getCompilerMessage());
    }

    @Test
    void scorer自身编译错误应判SE() throws Exception {
        String badScorer = "this is not valid c++ at all !!!\n";
        JudgeResult r = judge(AC_SOLUTION, badScorer);
        assertEquals(JudgeStatus.SE, r.getStatus(),
                "scorer 编译失败期望 SE，实际 " + r.getStatus());
        assertNotNull(r.getCompilerMessage());
    }

    @Test
    void grader自身编译错误应判SE() throws Exception {
        String badGrader = "this is not valid c++ at all !!!\n";
        JudgeResult r = judgeWithGrader(AC_SOLUTION, badGrader);
        assertEquals(JudgeStatus.SE, r.getStatus(),
                "grader 编译失败期望 SE，实际 " + r.getStatus());
    }

    // ---- 辅助 ----

    private JudgeResult judge(String solution) throws Exception {
        return judge(solution, SCORER);
    }

    private JudgeResult judge(String solution, String scorerSource) throws Exception {
        return judgeWithGraderAndScorer(solution, GRADER, scorerSource, "add_grader.cpp");
    }

    private JudgeResult judgeWithGrader(String solution, String graderSource) throws Exception {
        return judgeWithGraderAndScorer(solution, graderSource, SCORER, "add_grader.cpp");
    }

    private JudgeResult judgeWithGraderAndScorer(String solution, String graderSource,
                                                  String scorerSource, String graderName)
            throws Exception {
        // 创建 grader 目录
        Path graderDir = Files.createTempDirectory(tmp, "grader-");
        Files.writeString(graderDir.resolve(graderName), graderSource, StandardCharsets.UTF_8);
        Files.writeString(graderDir.resolve("add.h"), HEADER, StandardCharsets.UTF_8);

        // 创建 scorer 源码文件
        Path scorerPath = Files.createTempFile(tmp, "scorer-", ".cpp");
        Files.writeString(scorerPath, scorerSource, StandardCharsets.UTF_8);

        // 创建测试数据目录
        Path dataDir = Files.createTempDirectory(tmp, "scorer-cases-");
        Files.writeString(dataDir.resolve("1.in"), "3 5\n", StandardCharsets.UTF_8);
        Files.writeString(dataDir.resolve("1.out"), "8\n", StandardCharsets.UTF_8);
        Files.writeString(dataDir.resolve("2.in"), "10 20\n", StandardCharsets.UTF_8);
        Files.writeString(dataDir.resolve("2.out"), "30\n", StandardCharsets.UTF_8);

        JudgeRequest req = new JudgeRequest("cpp", solution, dataDir, 2000, 262144, "scorer", null);
        req.setGraderPath(graderDir.resolve(graderName));
        req.setGraderHeaderDir(graderDir);
        req.setScorerPath(scorerPath);
        return sandbox.judge(req);
    }
}
