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

/**
 * 多语言集成测试（阶段 6）：真实调用 isolate，验证 Python / Java 判题最小闭环。
 *
 * <p>Python：AC / WA / TLE / RE；Java：AC / WA / CE。C++ 回归见
 * {@link IsolateSandboxIntegrationTest}。</p>
 */
@Timeout(120)
class MultilangIntegrationTest {

    private final IsolateSandbox sandbox = IntegrationSandbox.create();

    @TempDir
    Path tmp;

    // ---- Python ----

    @Test
    void python正确应判AC() throws Exception {
        JudgeResult r = judge("python",
                "import sys\na, b = map(int, sys.stdin.read().split())\nprint(a + b)\n",
                caseData("3 5\n", "8\n"), 1000, 262144);
        assertEquals(JudgeStatus.AC, r.getStatus());
        assertEquals(1, r.getCases().size());
        assertEquals(JudgeStatus.AC, r.getCases().get(0).getStatus());
    }

    @Test
    void python错误应判WA() throws Exception {
        JudgeResult r = judge("python",
                "import sys\na, b = map(int, sys.stdin.read().split())\nprint(a - b)\n",
                caseData("3 5\n", "8\n"), 1000, 262144);
        assertEquals(JudgeStatus.WA, r.getStatus());
    }

    @Test
    void python死循环应判TLE() throws Exception {
        JudgeResult r = judge("python",
                "while True:\n    pass\n",
                caseData("", "0\n"), 1000, 262144);
        assertEquals(JudgeStatus.TLE, r.getStatus());
    }

    @Test
    void python运行时异常应判RE() throws Exception {
        JudgeResult r = judge("python",
                "raise RuntimeError('boom')\n",
                caseData("", "0\n"), 1000, 262144);
        assertEquals(JudgeStatus.RE, r.getStatus());
    }

    // ---- Java ----

    @Test
    void java正确应判AC() throws Exception {
        JudgeResult r = judge("java",
                "import java.util.Scanner;\n"
                        + "public class Main { public static void main(String[] args) {\n"
                        + "  Scanner sc = new Scanner(System.in);\n"
                        + "  long a = sc.nextLong(), b = sc.nextLong();\n"
                        + "  System.out.println(a + b);\n"
                        + "} }\n",
                caseData("3 5\n", "8\n"), 1000, 262144);
        assertEquals(JudgeStatus.AC, r.getStatus());
        assertEquals(1, r.getCases().size());
        assertEquals(JudgeStatus.AC, r.getCases().get(0).getStatus());
    }

    @Test
    void java错误应判WA() throws Exception {
        JudgeResult r = judge("java",
                "import java.util.Scanner;\n"
                        + "public class Main { public static void main(String[] args) {\n"
                        + "  Scanner sc = new Scanner(System.in);\n"
                        + "  long a = sc.nextLong(), b = sc.nextLong();\n"
                        + "  System.out.println(a - b);\n"
                        + "} }\n",
                caseData("3 5\n", "8\n"), 1000, 262144);
        assertEquals(JudgeStatus.WA, r.getStatus());
    }

    @Test
    void java编译错误应判CE() throws Exception {
        JudgeResult r = judge("java",
                "public class Main { public static void main(String[] args) { this is not java\n",
                caseData("", "0\n"), 1000, 262144);
        assertEquals(JudgeStatus.CE, r.getStatus());
        assertNotNull(r.getCompilerMessage());
        assertFalse(r.getCompilerMessage().isBlank());
    }

    @Test
    void java运行时异常应判RE() throws Exception {
        JudgeResult r = judge("java",
                "public class Main { public static void main(String[] args) {\n"
                        + "  throw new RuntimeException(\"boom\");\n"
                        + "} }\n",
                caseData("", "0\n"), 1000, 262144);
        assertEquals(JudgeStatus.RE, r.getStatus());
    }

    @Test
    void java内存超限应判MLE() throws Exception {
        // 逐块累积堆内存：-Xmx 设为题面内存限制后，堆 + JVM 开销略超 --cg-mem 时由 cgroup OOM 报 MLE，
        // 而非 JVM 默认小堆提前抛 OutOfMemoryError 退化为 RE。
        JudgeResult r = judge("java",
                "import java.util.ArrayList;\n"
                        + "public class Main { public static void main(String[] args) {\n"
                        + "  ArrayList<byte[]> list = new ArrayList<>();\n"
                        + "  while (true) { list.add(new byte[4 * 1024 * 1024]); }\n"
                        + "} }\n",
                caseData("", "0\n"), 5000, 262144);
        assertEquals(JudgeStatus.MLE, r.getStatus());
    }

    @Test
    void java内部类多class应判AC() throws Exception {
        // 内部类会额外产出 Main$Helper.class：验证编译产物全量拷入运行箱（TODO2）。
        JudgeResult r = judge("java",
                "public class Main {\n"
                        + "  static class Helper { long add(long a, long b) { return a + b; } }\n"
                        + "  public static void main(String[] args) {\n"
                        + "    java.util.Scanner sc = new java.util.Scanner(System.in);\n"
                        + "    long a = sc.nextLong(), b = sc.nextLong();\n"
                        + "    System.out.println(new Helper().add(a, b));\n"
                        + "  }\n"
                        + "}\n",
                caseData("3 5\n", "8\n"), 1000, 262144);
        assertEquals(JudgeStatus.AC, r.getStatus());
    }

    // ---- 辅助 ----

    private Path caseData(String in, String out) throws Exception {
        Path dataDir = Files.createTempDirectory(tmp, "case-");
        Files.writeString(dataDir.resolve("1.in"), in, StandardCharsets.UTF_8);
        Files.writeString(dataDir.resolve("1.out"), out, StandardCharsets.UTF_8);
        return dataDir;
    }

    private JudgeResult judge(String lang, String source, Path dataDir, int timeMs, int memKb) {
        JudgeRequest req = new JudgeRequest(lang, source, dataDir, timeMs, memKb, "diff");
        return sandbox.judge(req);
    }
}
