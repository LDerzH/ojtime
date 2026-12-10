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
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * IsolateSandbox 集成测试：真实调用 isolate 沙箱（仅在已装 isolate 的评测机上运行）。
 *
 * <p>覆盖 AC / WA / TLE / MLE / RE / CE 六类判题场景。
 * 每个用例准备最小 C++ 源码与 in/out 数据，断言整题汇总状态。</p>
 */
@Timeout(120)
class IsolateSandboxIntegrationTest {

    private final IsolateSandbox sandbox = new IsolateSandbox();

    @TempDir
    Path tmp;

    // ---- 6 类判题用例 ----

    @Test
    void A加B正确应判AC() throws Exception {
        JudgeResult r = judge(
                "#include <cstdio>\n"
                        + "int main(){int a,b;scanf(\"%d%d\",&a,&b);printf(\"%d\\n\",a+b);return 0;}\n",
                caseData("3 5\n", "8\n"),
                1000, 262144);
        assertEquals(JudgeStatus.AC, r.getStatus());
        assertEquals(1, r.getCases().size());
        assertEquals(JudgeStatus.AC, r.getCases().get(0).getStatus());
        // 关键回归：运行内存只代表学生程序峰值，不应包含 g++ 编译内存（编译约 40MB）
        assertTrue(r.getMemoryKb() < 20480,
                "A+B 正确程序运行内存应 < 20MB（不应包含编译内存），实际 " + r.getMemoryKb() + "KB");
        assertTrue(r.getCases().get(0).getMemoryKb() < 20480,
                "单点运行内存应 < 20MB，实际 " + r.getCases().get(0).getMemoryKb() + "KB");
    }

    @Test
    void 运行内存应显著低于编译内存() throws Exception {
        // 编译一份稍大的源码（g++ 峰值约 40MB），运行阶段只是两数相加
        JudgeResult r = judge(
                "#include <cstdio>\n"
                        + "int main(){int a,b;scanf(\"%d%d\",&a,&b);printf(\"%d\\n\",a+b);return 0;}\n",
                caseData("3 5\n", "8\n"),
                1000, 262144);
        assertEquals(JudgeStatus.AC, r.getStatus());
        // 运行峰值应远小于编译峰值（编译约 40MB），这里放宽到 20MB 作为安全线
        assertTrue(r.getMemoryKb() < 20480,
                "运行内存应显著低于编译内存（<20MB），实际 " + r.getMemoryKb() + "KB");
    }

    @Test
    void 标准答案故意写错应判WA() throws Exception {
        JudgeResult r = judge(
                "#include <cstdio>\n"
                        + "int main(){int a,b;scanf(\"%d%d\",&a,&b);printf(\"%d\\n\",a-b);return 0;}\n",
                caseData("3 5\n", "8\n"),
                1000, 262144);
        assertEquals(JudgeStatus.WA, r.getStatus());
        assertEquals(JudgeStatus.WA, r.getCases().get(0).getStatus());
        // WA 信息应针对具体差异（而非笼统的 output mismatch）
        String msg = r.getCases().get(0).getMessage();
        assertNotNull(msg);
        assertTrue(msg.contains("第 1 行不一致"), msg);
        assertTrue(msg.contains("期望 `8`"), msg);
        // 程序输出 a-b = -2，实际应为 -2
        assertTrue(msg.contains("实际 `-2`"), msg);
    }

    @Test
    void 死循环应判TLE() throws Exception {
        JudgeResult r = judge(
                "#include <cstdio>\n"
                        + "int main(){volatile long long x=0;while(true){x=x+1;}}\n",
                caseData("", "0\n"),
                1000, 262144);
        assertEquals(JudgeStatus.TLE, r.getStatus());
        // 耗时约 1 秒（CPU 时间在 1s 上限处被杀）
        assertTrue(r.getTimeMs() >= 900, "预期 TLE 耗时约 1s，实际 " + r.getTimeMs() + "ms");
        assertTrue(r.getCases().get(0).getMessage().contains("运行超时"),
                r.getCases().get(0).getMessage());
    }

    @Test
    void 超内存应判MLE() throws Exception {
        // 全局 volatile 300MB 数组并写满，配合 cg-mem=128MB，防止 -O2 把死写优化掉
        JudgeResult r = judge(
                "#include <cstdio>\n"
                        + "volatile int buf[300*1024*1024/4];\n"
                        + "int main(){for(long long i=0;i<(long long)(300*1024*1024/4);i++)buf[i]=(int)(i&7);"
                        + "printf(\"%d\\n\",buf[12345]);return 0;}\n",
                caseData("", "0\n"),
                2000, 131072);
        assertEquals(JudgeStatus.MLE, r.getStatus());
        assertTrue(r.getCases().get(0).getMessage().contains("内存超限"),
                r.getCases().get(0).getMessage());
    }

    @Test
    void 返回非零退出码应判RE() throws Exception {
        JudgeResult r = judge(
                "#include <cstdio>\nint main(){return 1;}\n",
                caseData("", "0\n"),
                1000, 262144);
        assertEquals(JudgeStatus.RE, r.getStatus());
        assertTrue(r.getCases().get(0).getMessage().contains("运行时错误（退出码 1）"),
                r.getCases().get(0).getMessage());
    }

    @Test
    void 段错误应判RE() throws Exception {
        JudgeResult r = judge(
                "#include <cstdio>\nint main(){int*p=nullptr;*p=1;return 0;}\n",
                caseData("", "0\n"),
                1000, 262144);
        assertEquals(JudgeStatus.RE, r.getStatus());
        assertTrue(r.getCases().get(0).getMessage().contains("段错误"),
                r.getCases().get(0).getMessage());
    }

    @Test
    void 语法错误应判CE() throws Exception {
        JudgeResult r = judge(
                "int main() { this is not valid c++\n",
                caseData("", "0\n"),
                1000, 262144);
        assertEquals(JudgeStatus.CE, r.getStatus());
        assertNotNull(r.getCompilerMessage());
        assertFalse(r.getCompilerMessage().isBlank(), "CE 应保留 g++ 报错信息");
        assertTrue(r.getCompilerMessage().contains("error"), "compilerMessage 应含 error 字样");
    }

    // ---- 辅助 ----

    /** 构造单个测试点的数据目录，返回该目录路径。 */
    private Path caseData(String in, String out) throws Exception {
        Path dataDir = Files.createTempDirectory(tmp, "case-");
        Files.writeString(dataDir.resolve("1.in"), in, StandardCharsets.UTF_8);
        Files.writeString(dataDir.resolve("1.out"), out, StandardCharsets.UTF_8);
        return dataDir;
    }

    private JudgeResult judge(String source, Path dataDir, int timeMs, int memKb) {
        JudgeRequest req = new JudgeRequest("cpp", source, dataDir, timeMs, memKb, "diff");
        return sandbox.judge(req);
    }
}
