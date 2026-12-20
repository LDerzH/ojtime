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
 * testlib.h 风格 checker 集成测试（阶段67）：真实调用 isolate 沙箱，验证 checker 编译/运行闭环。
 *
 * <p>判定约定（testlib.h）：命令行 {@code ./checker input output answer}；
 * 退出码 {@code _ok(0)}=AC、{@code _wa(1)}=WA、{@code _pe(2)}=PE、{@code _fail(3)}=SE。</p>
 *
 * <p>checker 语义（对输入 n、输出整数 x）：x 越界 → {@code _wa}；x 合法但输出多余内容 → {@code _pe}；
 * x 合法且无多余内容 → {@code _ok}。</p>
 */
@Timeout(180)
class TestlibCheckerIntegrationTest {

    private final IsolateSandbox sandbox = IntegrationSandbox.create();

    @TempDir
    Path tmp;

    /** 用 testlib.h 写的 range checker：要求输出为 [1,n] 内整数，且无多余内容。 */
    private static final String TESTLIB_RANGE_CHECKER =
            "#include \"testlib.h\"\n"
            + "int main(int argc, char* argv[]) {\n"
            + "    registerTestlibCmd(argc, argv);\n"
            + "    int n = inf.readInt();\n"
            + "    long long x = ouf.readLong();\n"
            + "    if (x < 1 || x > n) quitf(_wa, \"x=%lld not in [1,%d]\", x, n);\n"
            + "    if (!ouf.seekEof()) quitf(_pe, \"extra output after x=%lld\", x);\n"
            + "    quitf(_ok, \"accepted x=%lld\", x);\n"
            + "}\n";

    @Test
    void testlib合法输出应判AC() throws Exception {
        Path checker = writeChecker(TESTLIB_RANGE_CHECKER);
        JudgeResult r = judge(program("printf(\"3\\n\");"),
                caseData("10\n", "10\n"), 1000, 262144, checker);
        assertEquals(JudgeStatus.AC, r.getStatus(), () -> "cases=" + r.getCases());
        assertEquals(JudgeStatus.AC, r.getCases().get(0).getStatus());
    }

    @Test
    void testlib越界输出应判WA() throws Exception {
        Path checker = writeChecker(TESTLIB_RANGE_CHECKER);
        JudgeResult r = judge(program("printf(\"11\\n\");"),
                caseData("10\n", "10\n"), 1000, 262144, checker);
        assertEquals(JudgeStatus.WA, r.getStatus(), () -> "cases=" + r.getCases());
        assertEquals(JudgeStatus.WA, r.getCases().get(0).getStatus());
        assertTrue(r.getCases().get(0).getMessage().contains("_wa")
                        || r.getCases().get(0).getMessage().contains("not in"),
                () -> "message=" + r.getCases().get(0).getMessage());
    }

    @Test
    void testlib多余内容应判PE() throws Exception {
        Path checker = writeChecker(TESTLIB_RANGE_CHECKER);
        JudgeResult r = judge(program("printf(\"3 extra\\n\");"),
                caseData("10\n", "10\n"), 1000, 262144, checker);
        assertEquals(JudgeStatus.PE, r.getStatus(), () -> "cases=" + r.getCases());
        assertEquals(JudgeStatus.PE, r.getCases().get(0).getStatus());
    }

    @Test
    void testlibChecker编译失败应判SE() throws Exception {
        Path checker = writeChecker("#include \"testlib.h\"\nint main(){ this is not valid c++; }\n");
        JudgeResult r = judge(program("printf(\"3\\n\");"),
                caseData("10\n", "10\n"), 1000, 262144, checker);
        assertEquals(JudgeStatus.SE, r.getStatus(), () -> "cases=" + r.getCases());
    }

    @Test
    void verifyCheckerCompile支持testlib() {
        // 内置 testlib.h 可被读取
        assertNotNull(IsolateSandbox.testlibSource(), "vendored testlib.h 应随 judge-core 资源提供");
        assertFalse(IsolateSandbox.testlibSource().isBlank());
        // 引用 testlib.h 的合法 checker 编译通过
        assertNull(sandbox.verifyCheckerCompile(TESTLIB_RANGE_CHECKER));
        // 语法错误返回错误信息
        String err = sandbox.verifyCheckerCompile(
                "#include \"testlib.h\"\nint main(){ registerTestlibCmd(0,0); this is bad }\n");
        assertNotNull(err);
        assertFalse(err.isBlank());
    }

    @Test
    void isTestlibChecker识别include() {
        assertTrue(IsolateSandbox.isTestlibChecker(TESTLIB_RANGE_CHECKER));
        assertTrue(IsolateSandbox.isTestlibChecker("#include <testlib.h>\n"));
        assertTrue(IsolateSandbox.isTestlibChecker("#  include  \"testlib.h\" // ok\n"));
        assertFalse(IsolateSandbox.isTestlibChecker("#include <cstdio>\nint main(){return 0;}\n"));
        assertFalse(IsolateSandbox.isTestlibChecker(""));
        assertFalse(IsolateSandbox.isTestlibChecker(null));
    }

    // ---- 辅助 ----

    /** 把裸语句包成一个最小 C++ 程序（main 内执行）。 */
    private static String program(String body) {
        return "#include <cstdio>\nint main(){ " + body + " return 0; }\n";
    }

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

    private JudgeResult judge(String source, Path dataDir, int timeMs, int memKb, Path spjPath) {
        JudgeRequest req = new JudgeRequest("cpp", source, dataDir, timeMs, memKb, "spj", spjPath);
        return sandbox.judge(req);
    }
}
