package com.ojtime.judge.sandbox;

import com.ojtime.judge.enums.RunStatus;
import com.ojtime.judge.model.RunRequest;
import com.ojtime.judge.model.RunResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 自测运行（run-once）集成测试（阶段59）：真实调用 isolate 沙箱（仅在已装 isolate 的评测机上运行）。
 *
 * <p>覆盖 OK / CE / RE / TLE / MLE、stdout/stderr 回传、无输入、输出截断标记，
 * 以及 Python 多语言。</p>
 */
@Timeout(180)
class SelfRunIntegrationTest {

    private final IsolateSandbox sandbox = IntegrationSandbox.create();

    /** 与生产一致：自测使用 1000 起的槽位（isolate box 4000/4001），与判题 box 0 错开。 */
    private static final int BOX = 1000;

    private RunResult run(String lang, String source, String input, int timeMs, int memKb, int outBytes) {
        return sandbox.run(new RunRequest(lang, source, input, timeMs, memKb, outBytes), BOX);
    }

    @Test
    void cpp正常输出应OK并回显stdout() {
        RunResult r = run("cpp",
                "#include <cstdio>\nint main(){int a,b;scanf(\"%d%d\",&a,&b);printf(\"%d\\n\",a+b);return 0;}\n",
                "3 5\n", 5000, 262144, 65536);
        assertEquals(RunStatus.OK, r.getStatus());
        assertEquals("8\n", r.getStdout());
        assertFalse(r.isTruncated());
        // 运行内存不应包含 g++ 编译内存（编译箱与运行箱分离）
        assertTrue(r.getMemoryKb() < 20480, "运行内存应 < 20MB，实际 " + r.getMemoryKb() + "KB");
    }

    @Test
    void 无输入应正常OK() {
        RunResult r = run("cpp",
                "#include <cstdio>\nint main(){printf(\"hello\\n\");return 0;}\n",
                null, 5000, 262144, 65536);
        assertEquals(RunStatus.OK, r.getStatus());
        assertEquals("hello\n", r.getStdout());
    }

    @Test
    void stderr应被回传() {
        RunResult r = run("cpp",
                "#include <cstdio>\nint main(){fprintf(stderr,\"boom\\n\");return 0;}\n",
                "", 5000, 262144, 65536);
        assertEquals(RunStatus.OK, r.getStatus());
        assertTrue(r.getStderr().contains("boom"), "stderr 应含 boom，实际: " + r.getStderr());
    }

    @Test
    void 语法错误应判CE() {
        RunResult r = run("cpp", "int main() { this is not valid c++\n", "", 5000, 262144, 65536);
        assertEquals(RunStatus.CE, r.getStatus());
        assertNotNull(r.getCompileMessage());
        assertTrue(r.getCompileMessage().contains("error"), "compileMessage 应含 error 字样");
    }

    @Test
    void 非零退出码应判RE() {
        RunResult r = run("cpp", "#include <cstdio>\nint main(){return 3;}\n", "", 5000, 262144, 65536);
        assertEquals(RunStatus.RE, r.getStatus());
    }

    @Test
    void 死循环应判TLE() {
        RunResult r = run("cpp",
                "#include <cstdio>\nint main(){volatile long long x=0;while(true){x=x+1;}}\n",
                "", 1000, 262144, 65536);
        assertEquals(RunStatus.TLE, r.getStatus());
        assertTrue(r.getTimeMs() >= 900, "预期 TLE 约 1s，实际 " + r.getTimeMs() + "ms");
    }

    @Test
    void 超内存应判MLE() {
        RunResult r = run("cpp",
                "#include <cstdio>\n"
                        + "volatile int buf[300*1024*1024/4];\n"
                        + "int main(){for(long long i=0;i<(long long)(300*1024*1024/4);i++)buf[i]=(int)(i&7);"
                        + "printf(\"%d\\n\",buf[12345]);return 0;}\n",
                "", 2000, 131072, 65536);
        assertEquals(RunStatus.MLE, r.getStatus());
    }

    @Test
    void 输出超出上限应截断并标记() {
        RunResult r = run("cpp",
                "#include <cstdio>\nint main(){for(int i=0;i<200000;i++)putchar('A');return 0;}\n",
                "", 5000, 262144, 65536);
        assertEquals(RunStatus.OK, r.getStatus());
        assertTrue(r.isTruncated(), "超过 64KB 应标记截断");
        assertEquals(65536, r.getStdout().length(), "截断后应恰好保留上限字节数");
    }

    @Test
    void python正确应OK() {
        RunResult r = run("python",
                "import sys\na,b=map(int,sys.stdin.read().split())\nprint(a+b)\n",
                "3 5\n", 5000, 262144, 65536);
        assertEquals(RunStatus.OK, r.getStatus());
        assertEquals("8\n", r.getStdout());
    }
}
