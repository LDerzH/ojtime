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
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 抗抖动集成测试：时限宽容系数 + TLE/MLE 智能重试（真实调用 isolate）。
 *
 * <p>重试语义：每测试点首次 TLE/MLE 时重跑该点（重建运行箱 → 计时/cgroup 归零）。</p>
 */
@Timeout(180)
class ToleranceRetryIntegrationTest {

    private final IsolateSandbox sandbox = new IsolateSandbox();

    @TempDir
    Path tmp;

    /**
     * 宽容系数：一个耗时约 1.5s 的程序，题面时限 1000ms。
     * 系数 1.0 → TLE；系数 1.5 → AC（实际时限 1500ms）。
     */
    @Test
    void 宽容系数放大后应过() throws Exception {
        String src = busyProgram(1300L * 1000 * 1000); // 约 1.3e9 次依赖链，实测约 1.3s
        Path data = oneCase("3 4\n", "7\n");

        // 系数 1.0：应 TLE（retryCount=0 保证只跑一次，时限严格）
        JudgeRequest strict = base(src, data, 1000, 262144);
        strict.setToleranceFactor(1.0);
        strict.setRetryCount(0);
        JudgeResult r1 = sandbox.judge(strict);
        assertEquals(JudgeStatus.TLE, r1.getStatus(), "系数1.0应TLE，实际=" + r1.getStatus());

        // 系数 1.5：时限 1500ms，若程序在 1.5s 内跑完应 AC
        JudgeRequest lax = base(src, data, 1000, 262144);
        lax.setToleranceFactor(1.5);
        lax.setRetryCount(0);
        JudgeResult r2 = sandbox.judge(lax);
        assertEquals(JudgeStatus.AC, r2.getStatus(), "系数1.5应AC，实际=" + r2.getStatus());
        assertTrue(r2.getCases().get(0).getTimeMs() > 1000,
                "实际耗时应 > 1000ms（超出原时限），实际 " + r2.getCases().get(0).getTimeMs() + "ms");
    }

    /**
     * TLE 重试：一个必然 TLE 的死循环程序（时限 700ms）。
     * retryCount=0 → 跑 1 次；retryCount=2 → 跑 3 次。用整题耗时区分（约 0.7s vs 约 2.1s）。
     */
    @Test
    void TLE且retryCount大于0会重跑() throws Exception {
        String src = "#include <cstdio>\n"
                + "int main(){int a,b;scanf(\"%d%d\",&a,&b);volatile long long x=0;"
                + "while(true){x=x+1;}return 0;}\n";
        Path data = oneCase("3 4\n", "7\n");

        JudgeRequest noRetry = base(src, data, 700, 262144);
        noRetry.setRetryCount(0);
        long t0 = System.currentTimeMillis();
        JudgeResult r0 = sandbox.judge(noRetry);
        long d0 = System.currentTimeMillis() - t0;
        assertEquals(JudgeStatus.TLE, r0.getStatus());

        JudgeRequest retry = base(src, data, 700, 262144);
        retry.setRetryCount(2);
        long t1 = System.currentTimeMillis();
        JudgeResult r2 = sandbox.judge(retry);
        long d2 = System.currentTimeMillis() - t1;
        assertEquals(JudgeStatus.TLE, r2.getStatus(), "重试耗尽仍应记TLE");

        // 重试 2 次 = 最多跑 3 次，整题耗时应显著大于不重试（约 3 倍）
        assertTrue(d2 > d0 * 2, "重试后耗时(" + d2 + "ms)应 > 不重试(" + d0 + "ms)的 2 倍");
        assertTrue(d2 >= 2000, "retryCount=2、每次700ms，总耗时约2.1s，实际 " + d2 + "ms");
    }

    /**
     * AC 不触发重试：一个耗时约 300ms 的 AC 程序，retryCount=5。
     * 若 AC 被错误重试会耗时约 1.8s；断言整题耗时 < 1.2s 证明确实只跑 1 次。
     */
    @Test
    void AC不触发重试() throws Exception {
        String src = busyProgram(300L * 1000 * 1000); // 约 300ms
        Path data = oneCase("3 4\n", "7\n");
        JudgeRequest req = base(src, data, 5000, 262144);
        req.setRetryCount(5);
        long t0 = System.currentTimeMillis();
        JudgeResult r = sandbox.judge(req);
        long d = System.currentTimeMillis() - t0;
        assertEquals(JudgeStatus.AC, r.getStatus(), "实际=" + r.getStatus());
        assertTrue(d < 1200, "AC 不应重试（耗时 " + d + "ms 偏大，疑似被重试）");
    }

    /** WA 不触发重试：结果稳定 WA。 */
    @Test
    void WA不触发重试() throws Exception {
        String src = "#include <cstdio>\n"
                + "int main(){int a,b;scanf(\"%d%d\",&a,&b);printf(\"%d\\n\",a-b);return 0;}\n";
        Path data = oneCase("3 4\n", "7\n");
        JudgeRequest req = base(src, data, 1000, 262144);
        req.setRetryCount(2);
        JudgeResult r = sandbox.judge(req);
        assertEquals(JudgeStatus.WA, r.getStatus());
    }

    /**
     * MLE 重试语义：一个必然 MLE 的大内存程序，retryCount=2 后仍记 MLE（重试不改变失败结论）。
     */
    @Test
    void MLE重试耗尽仍记MLE() throws Exception {
        String src = "#include <cstdio>\n"
                + "#include <cstdlib>\n"
                + "int main(){int a,b;scanf(\"%d%d\",&a,&b);"
                + "volatile char*p=(char*)malloc(400*1024*1024);"
                + "for(long long i=0;i<400LL*1024*1024;i+=4096)p[i]=1;"
                + "printf(\"x\\n\");return 0;}\n";
        Path data = oneCase("3 4\n", "7\n");
        JudgeRequest req = base(src, data, 2000, 131072);
        req.setRetryCount(2);
        JudgeResult r = sandbox.judge(req);
        assertEquals(JudgeStatus.MLE, r.getStatus(), "实际=" + r.getStatus());
    }

    // ---- 辅助 ----

    /** 生成一个「读取两数、忙等 count 次（依赖链，约 1 次/ns）、输出和」的 C++ 程序。 */
    private static String busyProgram(long count) {
        return "#include <cstdio>\n"
                + "int main(){int a,b;scanf(\"%d%d\",&a,&b);volatile unsigned long long x=12345;"
                + "for(long long i=0;i<" + count + "LL;i++)"
                + "{x=x*6364136223846793005ULL+1442695040888963407ULL;}"
                + "printf(\"%d\\n\",a+b);return 0;}\n";
    }

    private JudgeRequest base(String src, Path data, int timeMs, int memKb) {
        return new JudgeRequest("cpp", src, data, timeMs, memKb, "diff");
    }

    private Path oneCase(String in, String out) throws Exception {
        Path dataDir = Files.createTempDirectory(tmp, "tol-");
        Files.writeString(dataDir.resolve("1.in"), in, StandardCharsets.UTF_8);
        Files.writeString(dataDir.resolve("1.out"), out, StandardCharsets.UTF_8);
        return dataDir;
    }
}
