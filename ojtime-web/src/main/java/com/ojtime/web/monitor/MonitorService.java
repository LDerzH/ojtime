package com.ojtime.web.monitor;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.ojtime.web.auth.ActivityTracker;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.monitor.dto.MonitorSnapshotVO;
import com.ojtime.web.monitor.dto.OnlineUserVO;
import com.ojtime.web.record.entity.User;
import com.ojtime.web.record.mapper.UserMapper;
import com.zaxxer.hikari.HikariDataSource;
import com.zaxxer.hikari.HikariPoolMXBean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import javax.sql.DataSource;
import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryMXBean;
import java.lang.management.MemoryUsage;
import java.lang.management.RuntimeMXBean;
import java.lang.management.ThreadMXBean;
import java.lang.management.OperatingSystemMXBean;
import java.nio.file.FileStore;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * 运行监控服务（阶段100「便于网站管理」· 运行监控面板）。
 *
 * <p>权限：{@link PermKeys#SYSTEM_MONITOR}（管理员专属）。只读，不埋审计。</p>
 *
 * <p>数据来源：</p>
 * <ul>
 *   <li>JVM：{@link MemoryMXBean} / {@link ThreadMXBean} / {@link GarbageCollectorMXBean} / {@link RuntimeMXBean}</li>
 *   <li>CPU / 系统内存：{@code com.sun.management.OperatingSystemMXBean}</li>
 *   <li>磁盘：{@link FileStore}（根分区）</li>
 *   <li>连接池：HikariCP 的 {@link HikariPoolMXBean}</li>
 *   <li>在线用户：按最近活跃（见 {@link #onlineInfo()}）</li>
 * </ul>
 *
 * <p><b>不引新依赖</b>：全部走 JDK / Spring / 既有 HikariCP。</p>
 */
@Service
public class MonitorService {

    private static final Logger log = LoggerFactory.getLogger(MonitorService.class);

    private final DataSource dataSource;
    private final UserMapper userMapper;

    public MonitorService(DataSource dataSource, UserMapper userMapper) {
        this.dataSource = dataSource;
        this.userMapper = userMapper;
    }

    /** 组装一次运行快照。 */
    public MonitorSnapshotVO snapshot() {
        PermissionService.require(PermKeys.SYSTEM_MONITOR, "无权限查看运行监控");
        MonitorSnapshotVO vo = new MonitorSnapshotVO();
        vo.setGeneratedAt(OffsetDateTime.now().toString());
        vo.setJvm(jvmInfo());
        vo.setCpu(cpuInfo());
        vo.setSystemMemory(systemMemory());
        vo.setDisk(diskInfo());
        vo.setDbPool(dbPoolInfo());
        vo.setOnline(onlineInfo());
        vo.setRequestMetricsNote("站点未采集请求量指标（无请求埋点）。如需精确 QPS / 请求量，"
                + "需引入 Micrometer / 拦截器埋点，本次未做。");
        return vo;
    }

    // ------------------------------------------------------------------
    // JVM
    // ------------------------------------------------------------------

    private MonitorSnapshotVO.JvmInfo jvmInfo() {
        MonitorSnapshotVO.JvmInfo info = new MonitorSnapshotVO.JvmInfo();
        MemoryMXBean mem = ManagementFactory.getMemoryMXBean();
        MemoryUsage heap = mem.getHeapMemoryUsage();
        MemoryUsage nonHeap = mem.getNonHeapMemoryUsage();
        info.setHeapUsedBytes(heap.getUsed());
        info.setHeapCommittedBytes(heap.getCommitted());
        info.setHeapMaxBytes(heap.getMax());
        info.setNonHeapUsedBytes(nonHeap.getUsed());

        long gcCount = 0;
        long gcTime = 0;
        for (GarbageCollectorMXBean gc : ManagementFactory.getGarbageCollectorMXBeans()) {
            if (gc.getCollectionCount() > 0) {
                gcCount += gc.getCollectionCount();
            }
            if (gc.getCollectionTime() > 0) {
                gcTime += gc.getCollectionTime();
            }
        }
        info.setGcCount(gcCount);
        info.setGcTimeMs(gcTime);

        ThreadMXBean threads = ManagementFactory.getThreadMXBean();
        info.setThreadCount(threads.getThreadCount());
        info.setPeakThreadCount(threads.getPeakThreadCount());

        RuntimeMXBean rt = ManagementFactory.getRuntimeMXBean();
        info.setUptimeMs(rt.getUptime());
        info.setVmName(rt.getVmName());
        info.setJavaVersion(System.getProperty("java.version"));
        info.setAvailableProcessors(Runtime.getRuntime().availableProcessors());
        return info;
    }

    // ------------------------------------------------------------------
    // CPU / 系统内存
    // ------------------------------------------------------------------

    private MonitorSnapshotVO.CpuInfo cpuInfo() {
        MonitorSnapshotVO.CpuInfo info = new MonitorSnapshotVO.CpuInfo();
        info.setAvailableProcessors(Runtime.getRuntime().availableProcessors());
        info.setProcessCpuLoad(-1);
        info.setSystemCpuLoad(-1);
        info.setSystemLoadAverage(-1);
        try {
            OperatingSystemMXBean os = ManagementFactory.getOperatingSystemMXBean();
            info.setSystemLoadAverage(os.getSystemLoadAverage());
            if (os instanceof com.sun.management.OperatingSystemMXBean sun) {
                info.setProcessCpuLoad(sun.getProcessCpuLoad());
                info.setSystemCpuLoad(sun.getCpuLoad());
            }
        } catch (Exception e) {
            log.debug("读取 CPU 负载失败: {}", e.toString());
        }
        return info;
    }

    private MonitorSnapshotVO.MemoryInfo systemMemory() {
        MonitorSnapshotVO.MemoryInfo info = new MonitorSnapshotVO.MemoryInfo();
        try {
            OperatingSystemMXBean os = ManagementFactory.getOperatingSystemMXBean();
            if (os instanceof com.sun.management.OperatingSystemMXBean sun) {
                long total = sun.getTotalMemorySize();
                long free = sun.getFreeMemorySize();
                info.setTotalBytes(total);
                info.setFreeBytes(free);
                info.setUsedBytes(Math.max(0, total - free));
            }
        } catch (Exception e) {
            log.debug("读取系统内存失败: {}", e.toString());
        }
        return info;
    }

    // ------------------------------------------------------------------
    // 磁盘
    // ------------------------------------------------------------------

    private MonitorSnapshotVO.DiskInfo diskInfo() {
        MonitorSnapshotVO.DiskInfo info = new MonitorSnapshotVO.DiskInfo();
        String path = "/";
        info.setPath(path);
        try {
            FileStore store = Files.getFileStore(Paths.get(path));
            long total = store.getTotalSpace();
            long usable = store.getUsableSpace();
            info.setTotalBytes(total);
            info.setUsableBytes(usable);
            info.setUsedBytes(Math.max(0, total - usable));
        } catch (Exception e) {
            log.debug("读取磁盘信息失败: {}", e.toString());
        }
        return info;
    }

    // ------------------------------------------------------------------
    // 连接池
    // ------------------------------------------------------------------

    private MonitorSnapshotVO.DbPoolInfo dbPoolInfo() {
        MonitorSnapshotVO.DbPoolInfo info = new MonitorSnapshotVO.DbPoolInfo();
        info.setAvailable(false);
        if (!(dataSource instanceof HikariDataSource h)) {
            return info;
        }
        try {
            info.setMaxConnections(h.getMaximumPoolSize());
            info.setPoolName(h.getPoolName());
            HikariPoolMXBean pool = h.getHikariPoolMXBean();
            if (pool == null) {
                return info;
            }
            info.setAvailable(true);
            info.setActiveConnections(pool.getActiveConnections());
            info.setIdleConnections(pool.getIdleConnections());
            info.setWaitingThreads(pool.getThreadsAwaitingConnection());
            info.setTotalConnections(pool.getTotalConnections());
        } catch (Exception e) {
            log.debug("读取连接池信息失败: {}", e.toString());
        }
        return info;
    }

    // ------------------------------------------------------------------
    // 在线用户（近似）
    // ------------------------------------------------------------------

    /**
     * 在线用户（<b>按最近活跃</b>）：{@code last_active_at >= now() - 窗口}。
     * 活跃由 {@link ActivityTracker} 在已登录请求上节流上报。
     */
    private MonitorSnapshotVO.OnlineInfo onlineInfo() {
        int window = ActivityTracker.ONLINE_WINDOW_MINUTES;
        MonitorSnapshotVO.OnlineInfo info = new MonitorSnapshotVO.OnlineInfo();
        info.setWindowMinutes(window);
        info.setApproximate(false);
        info.setNote("在线 = 最近 " + window + " 分钟内有过请求活跃的用户（已登录 API 请求实时上报）。");
        try {
            long n = userMapper.selectCount(new LambdaQueryWrapper<User>()
                    .isNotNull(User::getLastActiveAt)
                    .ge(User::getLastActiveAt, OffsetDateTime.now().minusMinutes(window)));
            info.setOnlineUsers(n);
        } catch (Exception e) {
            log.debug("读取在线用户失败: {}", e.toString());
            info.setOnlineUsers(0);
        }
        return info;
    }

    /**
     * 在线用户名单（管理员）：最近 {@link ActivityTracker#ONLINE_WINDOW_MINUTES} 分钟内活跃，
     * 按 lastActiveAt 降序，上限 {@link ActivityTracker#ONLINE_LIST_LIMIT}。
     *
     * <p>仅管理员可见（调用方已校验 {@link PermKeys#SYSTEM_MONITOR}），返回真名。</p>
     */
    public List<OnlineUserVO> onlineUsers() {
        PermissionService.require(PermKeys.SYSTEM_MONITOR, "无权限查看在线名单");
        OffsetDateTime since = OffsetDateTime.now().minusMinutes(ActivityTracker.ONLINE_WINDOW_MINUTES);
        List<User> users = userMapper.selectOnlineUsers(since, ActivityTracker.ONLINE_LIST_LIMIT);
        return users.stream().map(u -> {
            OnlineUserVO vo = new OnlineUserVO();
            vo.setId(u.getId());
            vo.setUsername(u.getUsername());
            vo.setRealname(u.getRealname());
            vo.setLastActiveAt(u.getLastActiveAt() == null ? null : u.getLastActiveAt().toString());
            return vo;
        }).toList();
    }

    /** 在线窗口分钟数（供接口返回口径）。 */
    public int onlineWindowMinutes() {
        return ActivityTracker.ONLINE_WINDOW_MINUTES;
    }
}
