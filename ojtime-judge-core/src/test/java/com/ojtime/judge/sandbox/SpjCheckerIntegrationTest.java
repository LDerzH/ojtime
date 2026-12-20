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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * SPJ 特判集成测试：真实调用 isolate 沙箱，验证 checker 编译/运行最小闭环。
 *
 * <p>checker 调用约定（阶段 5）：{@code ./checker <input> <output> <answer>}，
 * 退出码 0=AC、非 0=WA；checker 超时/OOM/被信号杀死/编译失败 → SE。</p>
 */
@Timeout(120)
class SpjCheckerIntegrationTest {

    private final IsolateSandbox sandbox = IntegrationSandbox.create();

    @TempDir
    Path tmp;

    /** 校验「输出任意一个 [1,n] 之间的数」的自包含 checker 源码 */
    private static final String RANGE_CHECKER =
            "#include <cstdio>\n"
            + "int main(int argc,char**argv){\n"
            + "  FILE*fin=fopen(argv[1],\"r\");\n"
            + "  FILE*fout=fopen(argv[2],\"r\");\n"
            + "  int n=0;\n"
            + "  if(!fin||fscanf(fin,\"%d\",&n)!=1) return 1;\n"
            + "  long long x=0;\n"
            + "  if(!fout||fscanf(fout,\"%lld\",&x)!=1) return 1;\n"
            + "  if(fin)fclose(fin); if(fout)fclose(fout);\n"
            + "  if(x>=1&&x<=n) return 0;\n"
            + "  fprintf(stderr,\"wrong answer: %lld not in [1,%d]\\n\",x,n);\n"
            + "  return 1;\n"
            + "}\n";

    @Test
    void spj合法输出应判AC() throws Exception {
        Path checker = writeChecker(RANGE_CHECKER);
        JudgeResult r = judge(
                "#include <cstdio>\nint main(){int n;scanf(\"%d\",&n);printf(\"1\\n\");return 0;}\n",
                caseData("10\n", "10\n"),
                1000, 262144, "spj", checker);
        assertEquals(JudgeStatus.AC, r.getStatus());
        assertEquals(1, r.getCases().size());
        assertEquals(JudgeStatus.AC, r.getCases().get(0).getStatus());
        // 关键回归：SPJ 学生程序 memory 只算自身运行峰值，不含 g++ 也不含 checker
        assertTrue(r.getMemoryKb() < 20480,
                "SPJ 学生程序运行内存应 < 20MB，实际 " + r.getMemoryKb() + "KB");
    }

    @Test
    void spj越界输出应判WA() throws Exception {
        Path checker = writeChecker(RANGE_CHECKER);
        JudgeResult r = judge(
                "#include <cstdio>\nint main(){int n;scanf(\"%d\",&n);printf(\"%d\\n\",n+1);return 0;}\n",
                caseData("10\n", "10\n"),
                1000, 262144, "spj", checker);
        assertEquals(JudgeStatus.WA, r.getStatus());
        assertEquals(JudgeStatus.WA, r.getCases().get(0).getStatus());
    }

    @Test
    void checker非零退出应判WA() throws Exception {
        // checker 正常运行但返回非 0（其「错误答案」判定）→ 学生 WA
        Path checker = writeChecker("#include <cstdio>\nint main(int,char**){return 1;}\n");
        JudgeResult r = judge(
                "#include <cstdio>\nint main(){printf(\"1\\n\");return 0;}\n",
                caseData("10\n", "10\n"),
                1000, 262144, "spj", checker);
        assertEquals(JudgeStatus.WA, r.getStatus());
    }

    @Test
    void checker段错误应判SE() throws Exception {
        // checker 真正崩溃（段错误）→ SE（题目配置错误，非学生 WA）
        Path checker = writeChecker("int main(int,char**){int*p=0;*p=1;return 0;}\n");
        JudgeResult r = judge(
                "#include <cstdio>\nint main(){printf(\"1\\n\");return 0;}\n",
                caseData("10\n", "10\n"),
                1000, 262144, "spj", checker);
        assertEquals(JudgeStatus.SE, r.getStatus());
    }

    @Test
    void checker编译失败应判SE() throws Exception {
        Path checker = writeChecker("this is not valid c++ !!!\n");
        JudgeResult r = judge(
                "#include <cstdio>\nint main(){printf(\"1\\n\");return 0;}\n",
                caseData("10\n", "10\n"),
                1000, 262144, "spj", checker);
        assertEquals(JudgeStatus.SE, r.getStatus());
        assertNotNull(r.getCompilerMessage());
        assertTrue(r.getCompilerMessage().contains("checker 编译失败"), r.getCompilerMessage());
    }

    @Test
    void spj学生程序TLE仍应判TLE() throws Exception {
        // 学生程序死循环，与 checker 无关，仍按学生程序 TLE
        Path checker = writeChecker(RANGE_CHECKER);
        JudgeResult r = judge(
                "#include <cstdio>\nint main(){volatile long long x=0;while(true)x++;}\n",
                caseData("10\n", "10\n"),
                1000, 262144, "spj", checker);
        assertEquals(JudgeStatus.TLE, r.getStatus());
    }

    @Test
    void verifyCheckerCompile通过返回null() {
        assertNull(sandbox.verifyCheckerCompile(RANGE_CHECKER));
    }

    @Test
    void verifyCheckerCompile语法错误返回错误信息() {
        String err = sandbox.verifyCheckerCompile("int main(){ this is bad }\n");
        assertNotNull(err);
        assertFalse(err.isBlank());
        assertTrue(err.contains("error"), err);
    }

    // ---- 辅助 ----

    private Path writeChecker(String source) throws Exception {
        Path p = Files.createTempFile(tmp, "checker-", ".cpp");
        Files.writeString(p, source, StandardCharsets.UTF_8);
        return p;
    }

    private Path caseData(String in, String out) throws Exception {
        Path dataDir = Files.createTempDirectory(tmp, "case-");
        Files.writeString(dataDir.resolve("1.in"), in, StandardCharsets.UTF_8);
        Files.writeString(dataDir.resolve("1.out"), out, StandardCharsets.UTF_8);
        return dataDir;
    }

    private JudgeResult judge(String source, Path dataDir, int timeMs, int memKb,
                              String checkerType, Path spjPath) {
        JudgeRequest req = new JudgeRequest("cpp", source, dataDir, timeMs, memKb, checkerType, spjPath);
        return sandbox.judge(req);
    }
}
