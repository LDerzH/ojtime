package com.ojtime.judge.sandbox;

import com.ojtime.judge.enums.JudgeStatus;
import com.ojtime.judge.model.JudgeRequest;
import com.ojtime.judge.model.JudgeResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 判题并发集成测试（174）：模拟 JudgeDispatcher 的「N 个 worker 线程各自绑定独立 boxId」模型，
 * 验证<b>无重复判题、无资源冲突、不串题</b>。
 *
 * <p>与生产一致的并发模型：启动 N 个线程，每个线程永久占用一个 boxId（= 线程索引），
 * 各线程并发处理多条任务。因为 boxId 与线程一一对应，任何时刻都不会有两条判题共用同一 boxId。</p>
 *
 * <p>真实调用 isolate 沙箱，仅在已装 isolate 的评测机上运行。</p>
 */
@Timeout(400)
class ConcurrentJudgeIntegrationTest {

    private final IsolateSandbox sandbox = IntegrationSandbox.create();

    /** 每个 worker 线程用一个独立 boxId 并发判多条任务，全 AC 且不串题。 */
    @Test
    void 多worker并发判题应各自独立且结果正确() throws Exception {
        int workers = 4;          // 并发数（= boxId 数量）
        int tasksPerWorker = 4;   // 每个 worker 连续判几条
        int total = workers * tasksPerWorker;

        CountDownLatch start = new CountDownLatch(1);
        List<Thread> threads = new ArrayList<>();
        AtomicInteger okCount = new AtomicInteger(0);
        AtomicInteger doneCount = new AtomicInteger(0);
        ConcurrentLinkedQueue<String> failures = new ConcurrentLinkedQueue<>();

        for (int w = 0; w < workers; w++) {
            final int boxId = w;
            Thread t = new Thread(() -> {
                try {
                    start.await();
                } catch (InterruptedException e) {
                    return;
                }
                for (int t2 = 0; t2 < tasksPerWorker; t2++) {
                    // 每个任务用不同数据，可检测串题
                    final int a = boxId * 10000 + t2 * 7 + 1;
                    final int b = a + 3;
                    Path dir = null;
                    try {
                        dir = Files.createTempDirectory("oj-conc-w" + boxId + "-");
                        Files.writeString(dir.resolve("1.in"), a + " " + b + "\n");
                        Files.writeString(dir.resolve("1.out"), (a + b) + "\n");
                        String src = "#include <cstdio>\n"
                                + "int main(){int x,y;scanf(\"%d%d\",&x,&y);printf(\"%d\\n\",x+y);return 0;}\n";
                        JudgeRequest req = new JudgeRequest("cpp", src, dir, 5000, 262144, "diff");
                        JudgeResult r = sandbox.judge(req, boxId);
                        if (r.getStatus() == JudgeStatus.AC) {
                            okCount.incrementAndGet();
                        } else {
                            failures.add("box" + boxId + " task" + t2 + "(" + a + "+" + b + ") -> "
                                    + r.getStatus() + " msg=" + r.getCompilerMessage());
                        }
                    } catch (Throwable e) {
                        failures.add("box" + boxId + " task" + t2 + " EX " + e);
                    } finally {
                        cleanDir(dir);
                        doneCount.incrementAndGet();
                    }
                }
            }, "test-worker-" + w);
            threads.add(t);
            t.start();
        }

        start.countDown();
        for (Thread t : threads) {
            t.join(390_000);
        }

        assertEquals(total, doneCount.get(), "所有任务都应完成");
        assertTrue(failures.isEmpty(),
                "全部 " + total + " 条并发判题都应 AC，失败：" + failures);
        assertEquals(total, okCount.get());
    }

    /** 并发下 WA 与 AC 不串题：混合提交，各自得到正确判定。 */
    @Test
    void 并发下WA与AC不应串题() throws Exception {
        int workers = 3;
        int tasksPerWorker = 4;
        int total = workers * tasksPerWorker;

        CountDownLatch start = new CountDownLatch(1);
        List<Thread> threads = new ArrayList<>();
        AtomicInteger acCount = new AtomicInteger(0);
        AtomicInteger waCount = new AtomicInteger(0);
        ConcurrentLinkedQueue<String> unexpected = new ConcurrentLinkedQueue<>();

        for (int w = 0; w < workers; w++) {
            final int boxId = w;
            Thread t = new Thread(() -> {
                try {
                    start.await();
                } catch (InterruptedException e) {
                    return;
                }
                for (int t2 = 0; t2 < tasksPerWorker; t2++) {
                    final boolean shouldAc = (t2 % 2 == 0);
                    Path dir = null;
                    try {
                        dir = Files.createTempDirectory("oj-conc2-w" + boxId + "-");
                        Files.writeString(dir.resolve("1.in"), "10 20\n");
                        Files.writeString(dir.resolve("1.out"), "30\n");
                        String op = shouldAc ? "+" : "-";
                        String src = "#include <cstdio>\n"
                                + "int main(){int x,y;scanf(\"%d%d\",&x,&y);printf(\"%d\\n\",x" + op + "y);return 0;}\n";
                        JudgeRequest req = new JudgeRequest("cpp", src, dir, 5000, 262144, "diff");
                        JudgeResult r = sandbox.judge(req, boxId);
                        if (r.getStatus() == JudgeStatus.AC) {
                            acCount.incrementAndGet();
                            if (!shouldAc) unexpected.add("期望WA却AC box" + boxId + " t" + t2);
                        } else if (r.getStatus() == JudgeStatus.WA) {
                            waCount.incrementAndGet();
                            if (shouldAc) unexpected.add("期望AC却WA box" + boxId + " t" + t2);
                        } else {
                            unexpected.add("异常状态 " + r.getStatus() + " box" + boxId + " t" + t2);
                        }
                    } catch (Throwable e) {
                        unexpected.add("box" + boxId + " t" + t2 + " EX " + e);
                    } finally {
                        cleanDir(dir);
                    }
                }
            }, "test-worker2-" + w);
            threads.add(t);
            t.start();
        }

        start.countDown();
        for (Thread t : threads) {
            t.join(390_000);
        }

        assertTrue(unexpected.isEmpty(), "并发下不应串题：" + unexpected);
        assertEquals(total / 2, acCount.get(), "AC 数应正确");
        assertEquals(total / 2, waCount.get(), "WA 数应正确");
    }

    /** 动态输出上限：约 64KB 的大输出题应正常判 AC（不被固定 64KB 截断误伤）。 */
    @Test
    void 动态输出上限应不误伤正常大输出题() throws Exception {
        Path dir = Files.createTempDirectory("oj-dyn-");
        try {
            int n = 8000; // 每行一个数字，约 40KB 文本
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < n; i++) {
                sb.append(i).append('\n');
            }
            Files.writeString(dir.resolve("1.in"), String.valueOf(n) + "\n");
            Files.writeString(dir.resolve("1.out"), sb.toString());
            String src = "#include <cstdio>\n"
                    + "int main(){int n;scanf(\"%d\",&n);for(int i=0;i<n;i++)printf(\"%d\\n\",i);return 0;}\n";
            JudgeRequest req = new JudgeRequest("cpp", src, dir, 5000, 262144, "diff");
            JudgeResult r = sandbox.judge(req, 0);
            assertEquals(JudgeStatus.AC, r.getStatus(),
                    "大输出题应正常判 AC，不受动态上限误伤；msg=" + r.getCompilerMessage());
        } finally {
            cleanDir(dir);
        }
    }

    /** 动态输出上限：无限输出程序不应判 AC（读取端有界、不 OOM，最终 TLE/RE）。 */
    @Test
    void 动态输出上限应拦住无限输出() throws Exception {
        Path dir = Files.createTempDirectory("oj-inf-");
        try {
            Files.writeString(dir.resolve("1.in"), "1\n");
            Files.writeString(dir.resolve("1.out"), "1\n");
            String src = "#include <cstdio>\n"
                    + "int main(){for(;;)printf(\"1\\n\");return 0;}\n";
            JudgeRequest req = new JudgeRequest("cpp", src, dir, 1000, 262144, "diff");
            JudgeResult r = sandbox.judge(req, 0);
            assertTrue(r.getStatus() != JudgeStatus.AC,
                    "无限输出不应判 AC，实际 " + r.getStatus());
        } finally {
            cleanDir(dir);
        }
    }

    private static void cleanDir(Path dir) {
        if (dir == null) {
            return;
        }
        try (var s = Files.walk(dir)) {
            s.sorted(Comparator.reverseOrder()).forEach(p -> {
                try {
                    Files.deleteIfExists(p);
                } catch (Exception ignored) {
                }
            });
        } catch (Exception ignored) {
        }
    }
}
