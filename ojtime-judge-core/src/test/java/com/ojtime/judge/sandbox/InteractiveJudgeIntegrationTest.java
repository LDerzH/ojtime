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
 * 交互题集成测试：真实调用 isolate 沙箱，验证「交互器 ↔ 选手程序」双向管道闭环。
 *
 * <p>以经典「猜数」为例：交互器从测试点输入文件（{@code 1.in}）读入秘密数字 {@code secret}
 * （本题固定 42，范围 1..100），选手程序每次输出一个猜测，交互器回
 * {@code SMALL}（猜小了）/ {@code BIG}（猜大了）/ {@code OK}（命中）。</p>
 *
 * <p>退出码协议（见 {@code InteractiveJudge}）：交互器 0=AC、1=WA、3=SE。</p>
 */
@Timeout(180)
class InteractiveJudgeIntegrationTest {

    private final IsolateSandbox sandbox = IntegrationSandbox.create();

    @TempDir
    Path tmp;

    /** 交互器：从 argv[1] 读 secret；读不到合法猜测（含 EOF）→ WA(1)；命中 → AC(0)；超次 → WA(1)。 */
    private static final String INTERACTOR =
            "#include <cstdio>\n"
            + "int main(int argc, char** argv){\n"
            + "  int secret = 0;\n"
            + "  FILE* f = fopen(argv[1], \"r\");\n"
            + "  if(!f || fscanf(f, \"%d\", &secret) != 1){ if(f) fclose(f); return 3; }\n"
            + "  fclose(f);\n"
            + "  for(int cnt = 0; cnt < 40; cnt++){\n"
            + "    int g = 0;\n"
            + "    if(scanf(\"%d\", &g) != 1) return 1;\n"
            + "    if(g == secret){ printf(\"OK\\n\"); fflush(stdout); return 0; }\n"
            + "    if(g < secret) printf(\"SMALL\\n\"); else printf(\"BIG\\n\");\n"
            + "    fflush(stdout);\n"
            + "  }\n"
            + "  return 1;\n"
            + "}\n";

    /** 正确解：二分查找，读到 OK 退出。 */
    private static final String AC_SOLUTION =
            "#include <cstdio>\n"
            + "#include <cstring>\n"
            + "int main(){\n"
            + "  int lo = 1, hi = 100;\n"
            + "  char buf[64];\n"
            + "  while(lo <= hi){\n"
            + "    int mid = (lo + hi) / 2;\n"
            + "    printf(\"%d\\n\", mid); fflush(stdout);\n"
            + "    if(scanf(\"%63s\", buf) != 1) return 1;\n"
            + "    if(strcmp(buf, \"OK\") == 0) return 0;\n"
            + "    if(strcmp(buf, \"SMALL\") == 0) lo = mid + 1; else hi = mid - 1;\n"
            + "  }\n"
            + "  return 1;\n"
            + "}\n";

    /** 错误解：恒定猜 1（secret=42 时恒为 SMALL），读满 10 次后正常退出 → 交互器判 WA。 */
    private static final String WA_SOLUTION =
            "#include <cstdio>\n"
            + "int main(){\n"
            + "  char buf[64];\n"
            + "  for(int i = 0; i < 10; i++){\n"
            + "    printf(\"1\\n\"); fflush(stdout);\n"
            + "    if(scanf(\"%63s\", buf) != 1) break;\n"
            + "  }\n"
            + "  return 0;\n"
            + "}\n";

    @Test
    void 正确二分猜数应判AC() throws Exception {
        JudgeResult r = judge(AC_SOLUTION, INTERACTOR);
        assertEquals(JudgeStatus.AC, r.getStatus(),
                "期望 AC，实际 " + r.getStatus() + " msg=" + r.getCompilerMessage());
        assertEquals(1, r.getCases().size());
        assertEquals(JudgeStatus.AC, r.getCases().get(0).getStatus());
    }

    @Test
    void 错误解应判WA() throws Exception {
        JudgeResult r = judge(WA_SOLUTION, INTERACTOR);
        assertEquals(JudgeStatus.WA, r.getStatus(),
                "期望 WA，实际 " + r.getStatus() + " msg=" + r.getCompilerMessage());
        assertEquals(JudgeStatus.WA, r.getCases().get(0).getStatus());
    }

    @Test
    void 交互器编译失败应判SE() throws Exception {
        JudgeResult r = judge(AC_SOLUTION, "this is not valid c++ !!!\n");
        assertEquals(JudgeStatus.SE, r.getStatus());
        assertNotNull(r.getCompilerMessage());
        assertTrue(r.getCompilerMessage().contains("交互器"), r.getCompilerMessage());
    }

    // ---- 辅助 ----

    private JudgeResult judge(String solution, String interactorSource) throws Exception {
        Path interactor = Files.createTempFile(tmp, "interactor-", ".cpp");
        Files.writeString(interactor, interactorSource, StandardCharsets.UTF_8);

        Path dataDir = Files.createTempDirectory(tmp, "interactive-case-");
        Files.writeString(dataDir.resolve("1.in"), "42\n", StandardCharsets.UTF_8);

        JudgeRequest req = new JudgeRequest("cpp", solution, dataDir, 2000, 262144, "interactive", null);
        req.setInteractorPath(interactor);
        return sandbox.judge(req);
    }
}
