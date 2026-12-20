package com.ojtime.judge.language;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Java 语言（javac / java，约定 {@code public class Main}）。
 *
 * <p>源文件 {@code Main.java}，编译产物 {@code Main.class}（可能还有内部类 Main$1.class、
 * 多个顶层类的 .class），运行 {@code java Main}。</p>
 */
public final class JavaLanguage implements Language {

    /** javac / java 可执行文件绝对路径（box 内）。
     * <p>注意：本机 /usr/bin/java（17）与 /usr/bin/javac（21）经 alternatives 指向不同 JDK，
     * 直接用会导致 javac 21 编出的 class 在 java 17 上跑 UnsupportedClassVersionError。
     * 故统一锁定到 java-21（javac/java 同源），保证编译运行版本一致。</p> */
    private static final String JAVAC = "/usr/lib/jvm/java-21-openjdk-amd64/bin/javac";
    private static final String JAVA = "/usr/lib/jvm/java-21-openjdk-amd64/bin/java";

    /**
     * -Xmx 相对题面内存限制的上浮量（KB）。物理上限由 isolate --cg-mem（= 题面内存限制）强制，
     * 而 JVM 除堆外还有元空间/代码缓存/GC/线程栈等非堆开销；若 -Xmx ≤ --cg-mem，JVM 会先因
     * 提交堆失败而抛 OutOfMemoryError（退化为 RE），而非由 cgroup OOM 精确报 MLE。
     */
    private static final int JVM_HEAP_MARGIN_KB = 131072; // 128MB

    /**
     * JDK 系统配置目录（Debian/Ubuntu 把 conf/ 下若干 .properties 软链到
     * {@code /etc/java-&lt;版本&gt;-openjdk/}）。动态探测而非硬编码版本号，升级 JDK 无需改代码。
     */
    private static final String JDK_CONFIG_DIR = resolveJdkConfigDir();

    @Override
    public String sourceFileName() {
        return "Main.java";
    }

    @Override
    public boolean needsCompile() {
        return true;
    }

    @Override
    public List<String> compileCommand(String sourceFileName, String productName) {
        // javac 无 -o 参数，产物名固定为 Main.class（约定 public class Main）
        // 宿主机的核数和内存与沙箱配额无关。为编译器的类空间和原生内存预留余量，
        // 避免 javac 启动时耗尽 4 GiB 地址空间或 32 个进程/线程名额。
        return List.of(JAVAC, "-J-Xmx256m", "-J-XX:ActiveProcessorCount=2", "-J-XX:+UseSerialGC", sourceFileName);
    }

    @Override
    public List<String> runCommand(String productName) {
        return List.of(JAVA, mainClass(productName));
    }

    @Override
    public List<String> runCommand(String productName, int memoryLimitKb) {
        // 把 -Xmx 设成「题面内存限制 + 非堆开销余量」：让堆能一路提交到 RSS 越过 --cg-mem，
        // 由 cgroup OOM 精确报 MLE；否则 JVM 会在提交堆失败时自行抛 OutOfMemoryError 退化为 RE。
        return List.of(JAVA, "-Xmx" + (memoryLimitKb + JVM_HEAP_MARGIN_KB) + "k", mainClass(productName));
    }

    @Override
    public String compileProductName() {
        return "Main.class";
    }

    @Override
    public String compileProductSuffix() {
        // javac 可能产出多个 .class（Main.class + Main$1.class + 其他顶层类），需全部拷贝到运行箱
        return ".class";
    }

    @Override
    public int compileMemoryKb() {
        return 4194304; // 4GB：JVM 保留压缩类空间 1GB + 元空间 + 堆等虚拟地址
    }

    @Override
    public int runMemoryKb(int memoryLimitKb) {
        return Math.max(4194304, memoryLimitKb); // 至少 4GB 虚拟地址，物理内存仍由 --cg-mem 约束
    }

    @Override
    public int runProcesses() {
        return 64; // JVM 启动即需数十个线程（GC/JIT/VM 线程等）
    }

    @Override
    public List<String> extraDirArgs() {
        // Ubuntu JDK 的 java/javac 经 /etc/alternatives 符号链接定位（版本无关），且 conf/ 下的
        // .properties 软链到 /etc/java-<版本>-openjdk（版本相关，动态探测）。只读挂入沙箱。
        return List.of("--dir=/etc/alternatives", "--dir=" + JDK_CONFIG_DIR);
    }

    /** 从 productName（Main.class）得到主类名（Main），去掉 .class 后缀。 */
    private static String mainClass(String productName) {
        return productName.endsWith(".class")
                ? productName.substring(0, productName.length() - ".class".length())
                : productName;
    }

    /**
     * 从 /usr/bin/javac 解析真实 JDK 家目录，再跟随其 conf/ 下的软链拿到系统配置目录
     * （/etc/java-&lt;版本&gt;-openjdk）。避免硬编码版本号，升级 JDK 自动适配。
     */
    private static String resolveJdkConfigDir() {
        try {
            Path javacReal = Path.of(JAVAC).toRealPath(); // .../java-<版本>-openjdk-amd64/bin/javac
            Path conf = javacReal.getParent().getParent().resolve("conf");
            try (var stream = Files.list(conf)) {
                for (Path p : stream.toList()) {
                    if (Files.isSymbolicLink(p)) {
                        Path target = Files.readSymbolicLink(p);
                        if (target.isAbsolute() && target.getParent() != null) {
                            return target.getParent().toString(); // /etc/java-<版本>-openjdk
                        }
                    }
                }
            }
        } catch (IOException | RuntimeException e) {
            // 探测失败：回退历史路径（Ubuntu 21）
        }
        return "/etc/java-21-openjdk";
    }
}
