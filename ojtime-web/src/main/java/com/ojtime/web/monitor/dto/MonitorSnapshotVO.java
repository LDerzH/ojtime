package com.ojtime.web.monitor.dto;

import lombok.Data;

/**
 * 运行监控快照（阶段100「便于网站管理」· 运行监控面板）。
 *
 * <p>数据来源全部为 JVM 自带 JMX（{@code java.lang.management} /
 * {@code com.sun.management.OperatingSystemMXBean}）+ Spring 内置能力，
 * <b>不引入任何新依赖</b>。仅只读，不埋审计。</p>
 */
@Data
public class MonitorSnapshotVO {

    /** 生成时间（ISO-8601）。 */
    private String generatedAt;

    /** JVM 运行时。 */
    private JvmInfo jvm;

    /** CPU 负载。 */
    private CpuInfo cpu;

    /** 系统物理内存。 */
    private MemoryInfo systemMemory;

    /** 磁盘（根分区）。 */
    private DiskInfo disk;

    /** 数据库连接池（HikariCP）。 */
    private DbPoolInfo dbPool;

    /** 在线用户（近似）。 */
    private OnlineInfo online;

    /** 请求量说明（无请求埋点时的提示）。 */
    private String requestMetricsNote;

    /** JVM / 内存 / GC。 */
    @Data
    public static class JvmInfo {
        /** 堆已用（字节）。 */
        private long heapUsedBytes;
        /** 堆已提交（字节）。 */
        private long heapCommittedBytes;
        /** 堆上限（字节，-1 = 未限制）。 */
        private long heapMaxBytes;
        /** 非堆已用（字节）。 */
        private long nonHeapUsedBytes;
        /** GC 总次数。 */
        private long gcCount;
        /** GC 总耗时（毫秒）。 */
        private long gcTimeMs;
        /** 当前线程数。 */
        private int threadCount;
        /** 峰值线程数。 */
        private int peakThreadCount;
        /** JVM 运行时长（毫秒）。 */
        private long uptimeMs;
        /** 可用处理器数。 */
        private int availableProcessors;
        /** Java 版本。 */
        private String javaVersion;
        /** JVM 名称。 */
        private String vmName;
    }

    /** CPU 负载（取不到时为 -1）。 */
    @Data
    public static class CpuInfo {
        /** 进程 CPU 负载（0.0–1.0；-1 = 不可用）。 */
        private double processCpuLoad;
        /** 系统整体 CPU 负载（0.0–1.0；-1 = 不可用）。 */
        private double systemCpuLoad;
        /** 系统 1 分钟平均负载（-1 = 不可用）。 */
        private double systemLoadAverage;
        /** 可用处理器数。 */
        private int availableProcessors;
    }

    /** 系统物理内存。 */
    @Data
    public static class MemoryInfo {
        /** 物理内存总量（字节）。 */
        private long totalBytes;
        /** 空闲物理内存（字节）。 */
        private long freeBytes;
        /** 已用物理内存（字节）。 */
        private long usedBytes;
    }

    /** 磁盘分区。 */
    @Data
    public static class DiskInfo {
        /** 分区路径。 */
        private String path;
        /** 总容量（字节）。 */
        private long totalBytes;
        /** 可用容量（字节）。 */
        private long usableBytes;
        /** 已用容量（字节）。 */
        private long usedBytes;
    }

    /** 数据库连接池（HikariCP）。 */
    @Data
    public static class DbPoolInfo {
        /** 是否可用（DataSource 非 Hikari 或池未初始化 → false）。 */
        private boolean available;
        /** 池名。 */
        private String poolName;
        /** 活动连接数。 */
        private int activeConnections;
        /** 空闲连接数。 */
        private int idleConnections;
        /** 等待获取连接的线程数。 */
        private int waitingThreads;
        /** 总连接数。 */
        private int totalConnections;
        /** 最大连接数。 */
        private int maxConnections;
    }

    /** 在线用户（近似）。 */
    @Data
    public static class OnlineInfo {
        /** 在线用户数（近似）。 */
        private long onlineUsers;
        /** 近似窗口（分钟）。 */
        private int windowMinutes;
        /** 是否为近似值（无精确在线埋点，按「最近登录」估算 → true）。 */
        private boolean approximate;
        /** 口径说明。 */
        private String note;
    }
}
