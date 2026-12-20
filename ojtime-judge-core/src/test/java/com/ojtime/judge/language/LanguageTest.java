package com.ojtime.judge.language;

import com.ojtime.judge.model.CompileOptions;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 语言抽象单元测试（阶段 6）：纯 JUnit，不依赖 isolate，本地即可跑。
 *
 * <p>覆盖：工厂别名、各语言命令正确性、不识别语言抛异常并列出支持列表。</p>
 */
class LanguageTest {

    // ---- 工厂别名 ----

    @Test
    void 工厂识别cpp别名() {
        assertInstanceOf(CppLanguage.class, Languages.of("cpp"));
        assertInstanceOf(CppLanguage.class, Languages.of("C++"));
        assertInstanceOf(CppLanguage.class, Languages.of("CPP"));
    }

    @Test
    void 工厂识别python别名() {
        assertInstanceOf(PythonLanguage.class, Languages.of("py"));
        assertInstanceOf(PythonLanguage.class, Languages.of("python"));
        assertInstanceOf(PythonLanguage.class, Languages.of("python3"));
        assertInstanceOf(PythonLanguage.class, Languages.of("Python"));
    }

    @Test
    void 工厂识别java() {
        assertInstanceOf(JavaLanguage.class, Languages.of("java"));
        assertInstanceOf(JavaLanguage.class, Languages.of("JAVA"));
    }

    @Test
    void 不识别语言抛异常并列出支持列表() {
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> Languages.of("golang"));
        assertTrue(ex.getMessage().contains("golang"), ex.getMessage());
        assertTrue(ex.getMessage().contains("java"), ex.getMessage());
        assertTrue(ex.getMessage().contains("python"), ex.getMessage());
        assertTrue(ex.getMessage().contains("cpp"), ex.getMessage());
    }

    @Test
    void 空语言抛异常() {
        assertThrows(IllegalArgumentException.class, () -> Languages.of(null));
        assertThrows(IllegalArgumentException.class, () -> Languages.of("   "));
    }

    // ---- C++ ----

    @Test
    void cpp命令正确() {
        Language l = new CppLanguage();
        assertEquals("src.cpp", l.sourceFileName());
        assertTrue(l.needsCompile());
        assertEquals("src", l.compileProductName());
        assertEquals(List.of("/usr/bin/g++", "src.cpp", "-o", "src", "-O2", "-static-libstdc++"),
                l.compileCommand("src.cpp", "src"));
        assertEquals(List.of("./src"), l.runCommand("src"));
    }

    @Test
    void cpp编译选项组装正确() {
        Language l = new CppLanguage();
        // 指定标准 + 开 O2
        assertEquals(List.of("/usr/bin/g++", "src.cpp", "-o", "src", "-O2", "-std=c++17", "-static-libstdc++"),
                l.compileCommand("src.cpp", "src", new CompileOptions("c++17", true)));
        // 指定标准 + 关 O2
        assertEquals(List.of("/usr/bin/g++", "src.cpp", "-o", "src", "-std=c++14", "-static-libstdc++"),
                l.compileCommand("src.cpp", "src", new CompileOptions("c++14", false)));
        // 不指定标准（null）→ 不传 -std，默认开 O2
        assertEquals(List.of("/usr/bin/g++", "src.cpp", "-o", "src", "-O2", "-static-libstdc++"),
                l.compileCommand("src.cpp", "src", new CompileOptions(null, null)));
        // 空串标准归一为不传
        assertEquals(List.of("/usr/bin/g++", "src.cpp", "-o", "src", "-std=c++20", "-static-libstdc++"),
                l.compileCommand("src.cpp", "src", new CompileOptions("  c++20  ", false)));
        // options=null 等价旧行为
        assertEquals(l.compileCommand("src.cpp", "src"),
                l.compileCommand("src.cpp", "src", null));
    }

    @Test
    void pythonJava不受编译选项影响() {
        Language py = new PythonLanguage();
        Language java = new JavaLanguage();
        assertFalse(py.needsCompile());
        // 默认接口实现委托旧方法，行为不变
        assertEquals(java.compileCommand("Main.java", "Main.class"),
                java.compileCommand("Main.java", "Main.class", new CompileOptions("c++17", false)));
        assertEquals(List.of("/usr/lib/jvm/java-21-openjdk-amd64/bin/javac", "-J-Xmx256m",
                        "-J-XX:ActiveProcessorCount=2", "-J-XX:+UseSerialGC", "Main.java"),
                java.compileCommand("Main.java", "Main.class", new CompileOptions("c++17", false)));
        // python 无编译命令，仅确认工厂/接口默认不受影响
        assertEquals("src.py", py.sourceFileName());
    }

    // ---- Python ----

    @Test
    void python命令正确且无需编译() {
        Language l = new PythonLanguage();
        assertEquals("src.py", l.sourceFileName());
        assertFalse(l.needsCompile());
        assertEquals("src.py", l.compileProductName());
        assertEquals(List.of("/usr/bin/python3", "src.py"), l.runCommand("src.py"));
    }

    // ---- Java ----

    @Test
    void java命令正确() {
        Language l = new JavaLanguage();
        assertEquals("Main.java", l.sourceFileName());
        assertTrue(l.needsCompile());
        assertEquals("Main.class", l.compileProductName());
        assertEquals(".class", l.compileProductSuffix());
        assertEquals(List.of("/usr/lib/jvm/java-21-openjdk-amd64/bin/javac", "-J-Xmx256m",
                        "-J-XX:ActiveProcessorCount=2", "-J-XX:+UseSerialGC", "Main.java"),
                l.compileCommand("Main.java", "Main.class"));
        assertEquals(List.of("/usr/lib/jvm/java-21-openjdk-amd64/bin/java", "Main"), l.runCommand("Main.class"));
        // 感知内存限制：注入 -Xmx = 题面内存限制 + 非堆开销余量(128MB)，保证超限由 cgroup 报 MLE
        assertEquals(List.of("/usr/lib/jvm/java-21-openjdk-amd64/bin/java", "-Xmx393216k", "Main"),
                l.runCommand("Main.class", 262144));
    }

    // ---- 运行资源参数（--mem / --processes）----

    @Test
    void java运行资源参数更大() {
        Language java = new JavaLanguage();
        assertEquals(4194304, java.compileMemoryKb());
        assertEquals(4194304, java.runMemoryKb(262144));
        assertEquals(64, java.runProcesses());
        // extraDirArgs 动态探测 JDK 配置目录，不再硬编码版本号
        List<String> dirs = java.extraDirArgs();
        assertEquals(2, dirs.size());
        assertEquals("--dir=/etc/alternatives", dirs.get(0));
        assertTrue(dirs.get(1).startsWith("--dir=/etc/java-") && dirs.get(1).endsWith("-openjdk"),
                dirs.get(1));
    }

    @Test
    void cpp运行资源参数用默认值() {
        Language cpp = new CppLanguage();
        assertEquals(524288, cpp.compileMemoryKb());
        assertEquals(524288, cpp.runMemoryKb(131072));
        assertEquals(Math.max(524288, 1048576), cpp.runMemoryKb(1048576));
        assertEquals(10, cpp.runProcesses());
        assertTrue(cpp.extraDirArgs().isEmpty());
    }

    @Test
    void python运行资源参数用默认值() {
        Language py = new PythonLanguage();
        assertEquals(524288, py.compileMemoryKb());
        assertEquals(10, py.runProcesses());
        assertTrue(py.extraDirArgs().isEmpty());
    }
}
