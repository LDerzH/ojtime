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
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 抗抖动集成测试：时限宽容系数 + TLE/MLE 智能重试（真实调用 isolate）。
 *
 * <p>重试语义：CPU 配额耗尽直接结束，墙钟超时最多重试一次，MLE 按配置重试。</p>
 */
@Timeout(180)
class ToleranceRetryIntegrationTest {

    private final IsolateSandbox sandbox = IntegrationSandbox.create();

    @TempDir
    Path tmp;

    /**
     * 宽容系数：一个耗时约 1.25s 的程序，题面时限 1000ms。
     * 系数 1.0 → TLE；系数 1.5 → AC（实际时限 1500ms）。
     */
    @Test
    void 宽容系数放大后应过() throws Exception {
        // 使用进程的 CPU 时间，避免把特定机器的指令吞吐量当作固定值。
        String src = """
                #include <cstdio>
                #include <ctime>
                int main() {
                    while (std::clock() < 1.25 * CLOCKS_PER_SEC) {}
                    std::puts("7");
                }
                """;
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

    /** 检查实际执行次数，避免用不稳定的整题耗时（含排队和编译）推算是否重试。 */
    private List<Integer> attempts(JudgeRequest req, JudgeStatus expected) {
        req.setRecordId(-180L);
        List<Integer> attempts = new ArrayList<>();
        Logger logger = Logger.getLogger(IsolateSandbox.class.getName());
        Handler handler = new Handler() {
            @Override public void publish(LogRecord entry) {
                Object[] params = entry.getParameters();
                if (params != null && params.length == 7 && "-180".equals(params[0])) {
                    attempts.add((Integer) params[2]);
                }
            }
            @Override public void flush() {}
            @Override public void close() {}
        };
        logger.addHandler(handler);
        try {
            assertEquals(expected, sandbox.judge(req).getStatus());
            return attempts;
        } finally {
            logger.removeHandler(handler);
        }
    }

    @Test
    void CPU配额耗尽即使开启重试也只运行一次() throws Exception {
        String src = "int main() { volatile unsigned x=0; while(true) ++x; }";
        JudgeRequest req = base(src, oneCase("", "7\n"), 700, 262144);
        req.setRetryCount(2);
        assertEquals(List.of(1), attempts(req, JudgeStatus.TLE));
    }

    @Test
    void AC不触发重试() throws Exception {
        JudgeRequest req = base("#include <cstdio>\nint main(){puts(\"7\");}", oneCase("", "7\n"), 5000, 262144);
        req.setRetryCount(5);
        assertEquals(List.of(1), attempts(req, JudgeStatus.AC));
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
        assertEquals(List.of(1, 2, 3), attempts(req, JudgeStatus.MLE));
    }

    // ---- 辅助 ----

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
