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
 * 函数式交互题（grader）集成测试：真实调用 isolate 沙箱，验证「选手代码 + grader + 头文件」
 * 编译链接 → 逐点运行 → diff 比对 的完整闭环。
 *
 * <p>以「a + b」为例：头文件声明 {@code add(int, int)}，grader 读 add.in 中两个数、
 * 调用 add、结果写 add.out，与标准答案 diff 比对。</p>
 */
@Timeout(180)
class GraderJudgeIntegrationTest {

    private final IsolateSandbox sandbox = IntegrationSandbox.create();

    @TempDir
    Path tmp;

    /** 头文件：声明选手需实现的函数。 */
    private static final String HEADER =
            "#ifndef ADD_H\n"
            + "#define ADD_H\n"
            + "int add(int a, int b);\n"
            + "#endif\n";

    /** grader：含 main，读 add.in、调用 add、写 add.out。 */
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

    /** 正确解：返回 a + b。 */
    private static final String AC_SOLUTION =
            "#include \"add.h\"\n"
            + "int add(int a, int b) {\n"
            + "    return a + b;\n"
            + "}\n";

    /** 错误解：返回 a - b。 */
    private static final String WA_SOLUTION =
            "#include \"add.h\"\n"
            + "int add(int a, int b) {\n"
            + "    return a - b;\n"
            + "}\n";

    /** 编译错误解：语法错误。 */
    private static final String CE_SOLUTION =
            "#include \"add.h\"\n"
            + "int add(int a, int b) {\n"
            + "    return a + b   // 缺少分号\n"
            + "}\n";

    @Test
    void 正确加法应判AC() throws Exception {
        JudgeResult r = judge(AC_SOLUTION, GRADER, HEADER, "add_grader.cpp");
        assertEquals(JudgeStatus.AC, r.getStatus(),
                "期望 AC，实际 " + r.getStatus() + " msg=" + r.getCompilerMessage());
        assertEquals(2, r.getCases().size());
        for (var c : r.getCases()) {
            assertEquals(JudgeStatus.AC, c.getStatus(),
                    "测试点 " + c.getCaseIdx() + " 期望 AC，实际 " + c.getStatus());
        }
    }

    @Test
    void 错误减法应判WA() throws Exception {
        JudgeResult r = judge(WA_SOLUTION, GRADER, HEADER, "add_grader.cpp");
        assertEquals(JudgeStatus.WA, r.getStatus(),
                "期望 WA，实际 " + r.getStatus() + " msg=" + r.getCompilerMessage());
        assertTrue(r.getCases().size() > 0);
        for (var c : r.getCases()) {
            assertEquals(JudgeStatus.WA, c.getStatus(),
                    "测试点 " + c.getCaseIdx() + " 期望 WA，实际 " + c.getStatus());
        }
    }

    @Test
    void 编译错误应判CE() throws Exception {
        JudgeResult r = judge(CE_SOLUTION, GRADER, HEADER, "add_grader.cpp");
        assertEquals(JudgeStatus.CE, r.getStatus(),
                "期望 CE，实际 " + r.getStatus() + " msg=" + r.getCompilerMessage());
        assertNotNull(r.getCompilerMessage());
    }

    @Test
    void grader自身编译错误应判SE() throws Exception {
        String badGrader = "this is not valid c++ at all !!!\n";
        JudgeResult r = judge(AC_SOLUTION, badGrader, HEADER, "add_grader.cpp");
        assertEquals(JudgeStatus.SE, r.getStatus(),
                "期望 SE，实际 " + r.getStatus() + " msg=" + r.getCompilerMessage());
        assertNotNull(r.getCompilerMessage());
    }

    @Test
    void 词干推导正确() {
        // 验证从 grader 文件名推导词干的逻辑
        assertEquals("add", IsolateSandbox.deriveGraderStem("add_grader.cpp"));
        assertEquals("cake", IsolateSandbox.deriveGraderStem("cake_grader.cpp"));
        assertEquals("grader", IsolateSandbox.deriveGraderStem("grader.cpp"));
        assertEquals("my_problem", IsolateSandbox.deriveGraderStem("my_problem_grader.CPP"));
        assertEquals("test", IsolateSandbox.deriveGraderStem("test_grader.cc"));
        assertEquals("grader", IsolateSandbox.deriveGraderStem(""));
        assertEquals("grader", IsolateSandbox.deriveGraderStem(null));
    }

    // ---- 辅助 ----

    private JudgeResult judge(String solution, String graderSource, String headerSource, String graderName)
            throws Exception {
        // 创建 grader 目录
        Path graderDir = Files.createTempDirectory(tmp, "grader-");
        Files.writeString(graderDir.resolve(graderName), graderSource, StandardCharsets.UTF_8);
        Files.writeString(graderDir.resolve("add.h"), headerSource, StandardCharsets.UTF_8);

        // 创建测试数据目录
        Path dataDir = Files.createTempDirectory(tmp, "grader-cases-");
        Files.writeString(dataDir.resolve("1.in"), "3 5\n", StandardCharsets.UTF_8);
        Files.writeString(dataDir.resolve("1.out"), "8\n", StandardCharsets.UTF_8);
        Files.writeString(dataDir.resolve("2.in"), "10 20\n", StandardCharsets.UTF_8);
        Files.writeString(dataDir.resolve("2.out"), "30\n", StandardCharsets.UTF_8);

        JudgeRequest req = new JudgeRequest("cpp", solution, dataDir, 2000, 262144, "grader", null);
        req.setGraderPath(graderDir.resolve(graderName));
        req.setGraderHeaderDir(graderDir);
        return sandbox.judge(req);
    }
}
