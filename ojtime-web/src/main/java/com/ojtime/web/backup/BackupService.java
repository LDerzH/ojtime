package com.ojtime.web.backup;

import com.ojtime.web.audit.Audit;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.backup.dto.BackupFileVO;
import com.ojtime.web.backup.dto.BackupResultVO;
import com.ojtime.web.common.ResourceNotFoundException;
import com.ojtime.web.config.StorageProperties;
import com.ojtime.web.role.RolePermissionResolver;
import com.ojtime.web.setting.SystemSettingService;
import com.zaxxer.hikari.HikariDataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

import javax.sql.DataSource;
import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/**
 * 备份 / 恢复服务（阶段100「便于网站管理」）。
 *
 * <p>包含两部分：</p>
 * <ul>
 *   <li><b>数据库备份</b>：{@code pg_dump -Fc} 生成 {@code .dump} 文件</li>
 *   <li><b>文件数据备份</b>：{@code rsync -a --link-dest} 硬链接增量<b>快照目录</b>
 *       （每次生成一个完整快照目录，未变化文件硬链接到上一次快照，省磁盘）</li>
 * </ul>
 *
 * <p><b>权限</b>：全部接口需 {@link PermKeys#SYSTEM_BACKUP}（管理员专属）；
 * 其中「恢复」为<b>危险操作</b>，额外要求调用者为站点所有者
 * （{@link RolePermissionResolver#isOwner(Long)}，非所有者直接 403）。</p>
 *
 * <p>文件名严格白名单，下载 / 删除 / 恢复均先过校验，防目录穿越。</p>
 */
@Service
public class BackupService {

    private static final Logger log = LoggerFactory.getLogger(BackupService.class);

    /** 默认备份目录（配置项 {@code ojtime.backup.dir} 缺省值）。 */
    public static final String DEFAULT_BACKUP_DIR = "/home/ubuntu/backups/ojtime";

    /** 数据库备份文件名白名单。 */
    private static final Pattern NAME_PATTERN = Pattern.compile("^ojtime-\\d{8}-\\d{6}\\.dump$");

    /**
     * 文件备份快照目录名白名单。
     *
     * <ul>
     *   <li>{@code files-YYYYMMDD-HHmmss}：精简（不含 submissions）</li>
     *   <li>{@code files-full-YYYYMMDD-HHmmss}：完整（含 submissions）</li>
     * </ul>
     */
    private static final Pattern FILES_NAME_PATTERN =
            Pattern.compile("^files(-full)?-\\d{8}-\\d{6}$");

    /** 文件名里的时间戳格式。 */
    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");

    /** 单次 pg 命令超时（秒）。 */
    private static final long TIMEOUT_SECONDS = 120L;

    /** 文件备份 rsync / du 命令超时（秒）——文件可能很大。 */
    private static final long FILES_TIMEOUT_SECONDS = 300L;

    /** 进程级文件备份锁，防止并发跑多个。 */
    private static final Object FILES_BACKUP_LOCK = new Object();

    /** 子进程输出保留的最大长度（防极端情况撑爆内存）。 */
    private static final int MAX_PROC_OUTPUT = 8000;

    /** 默认保留备份份数（轮转）。 */
    public static final int DEFAULT_KEEP = 7;

    /** 文件备份默认包含的目录（相对于 storage root）。 */
    private static final String[] DEFAULT_FILE_DIRS =
            {"problem", "upload", "myfiles", "attachments"};

    /** 提交源码目录（可选，includeSubmissions=true 才包含）。 */
    private static final String SUBMISSIONS_DIR = "submissions";

    private final DataSource dataSource;
    private final SystemSettingService settingService;
    private final RolePermissionResolver permissionResolver;
    private final StorageProperties storageProperties;

    public BackupService(DataSource dataSource,
                         SystemSettingService settingService,
                         RolePermissionResolver permissionResolver,
                         StorageProperties storageProperties) {
        this.dataSource = dataSource;
        this.settingService = settingService;
        this.permissionResolver = permissionResolver;
        this.storageProperties = storageProperties;
    }

    /** 当前备份目录（从系统设置读取，支持热更新；每次调用即时读）。 */
    private Path backupDir() {
        String dir = settingService.getRaw("backup.dir");
        if (dir == null || dir.isBlank()) {
            dir = DEFAULT_BACKUP_DIR;
        }
        return Paths.get(dir).toAbsolutePath().normalize();
    }

    // ------------------------------------------------------------------
    // 数据库备份 / 恢复
    // ------------------------------------------------------------------
    // 写：一键备份 / 删除 / 恢复 / 轮转

    /** 一键备份（{@code system.backup}）：{@code pg_dump -Fc} 到备份目录。 */
    @Audit(action = "system.backup.create", targetType = "backup")
    public BackupResultVO backup() {
        PermissionService.require(PermKeys.SYSTEM_BACKUP, "无权限执行数据库备份");
        ensureDir();
        DbTarget db = resolveDbTarget();
        String name = "ojtime-" + OffsetDateTime.now().format(TS) + ".dump";
        Path out = backupDir().resolve(name);
        List<String> cmd = new ArrayList<>(List.of(
                "pg_dump", "-Fc",
                "-h", db.host, "-p", String.valueOf(db.port),
                "-U", db.user, "-d", db.db,
                "-f", out.toString()));
        runProcess(cmd, db.password, "备份失败", null, TIMEOUT_SECONDS);
        if (!Files.isRegularFile(out)) {
            throw new IllegalStateException("备份命令已结束但未生成文件: " + name);
        }
        log.info("数据库备份完成: {} ({} bytes)", name, safeSize(out));
        return toResult(out, name);
    }

    /** 删除备份文件（{@code system.backup}）。 */
    @Audit(action = "system.backup.delete", targetType = "backup", idArg = 0)
    public void delete(String name) {
        PermissionService.require(PermKeys.SYSTEM_BACKUP, "无权限删除备份文件");
        Path p = resolveExisting(name);
        try {
            Files.delete(p);
            log.info("删除备份文件: {}", name);
        } catch (IOException e) {
            throw new IllegalStateException("删除备份文件失败: " + e.getMessage(), e);
        }
    }

    /**
     * 恢复数据库（{@code system.backup} + <b>仅站点所有者</b>）。
     *
     * <p>流程：权限校验 → 所有者校验 → 文件名校验 → 站点名二次确认 →
     * <b>自动应急备份当前库</b> → {@code pg_restore --clean --if-exists}。</p>
     */
    @Audit(action = "system.backup.restore", targetType = "backup", idArg = 0)
    public BackupResultVO restore(String name, String confirm) {
        CurrentUser cu = PermissionService.require(PermKeys.SYSTEM_BACKUP, "无权限执行数据库恢复");
        // ⚠️ 仅站点所有者/系统账号可恢复（其余用户即便持有 system.backup 也拒）
        if (!permissionResolver.isProtected(cu.id())) {
            throw new AccessDeniedException("仅站点所有者/系统账号可执行数据库恢复");
        }
        Path src = resolveExisting(name);
        String siteName = currentSiteName();
        if (confirm == null || !confirm.trim().equalsIgnoreCase(siteName)) {
            throw new IllegalArgumentException("二次确认失败：请输入当前站点名「" + siteName + "」以确认恢复");
        }
        DbTarget db = resolveDbTarget();

        // 1) 恢复前先做一次当前库的应急备份（防恢复失败）
        String safetyName = "ojtime-" + OffsetDateTime.now().format(TS) + ".dump";
        Path safety = backupDir().resolve(safetyName);
        if (Files.exists(safety)) {
            safety = backupDir().resolve("ojtime-" + OffsetDateTime.now().plusSeconds(1).format(TS) + ".dump");
        }
        runProcess(new ArrayList<>(List.of(
                "pg_dump", "-Fc",
                "-h", db.host, "-p", String.valueOf(db.port),
                "-U", db.user, "-d", db.db,
                "-f", safety.toString())), db.password, "应急备份失败（已中止恢复）",
                null, TIMEOUT_SECONDS);
        log.warn("恢复前已生成应急备份: {}", safety.getFileName());

        // 2) 执行恢复
        runProcess(new ArrayList<>(List.of(
                "pg_restore", "--clean", "--if-exists",
                "-h", db.host, "-p", String.valueOf(db.port),
                "-U", db.user, "-d", db.db,
                src.toString())), db.password, "恢复失败", null, TIMEOUT_SECONDS);
        log.warn("数据库已从备份恢复: {}", name);

        return toResult(safety, safetyName);
    }

    /**
     * 轮转清理：仅保留最近 {@code keep} 份，其余删除（供定时任务调用，无权限校验）。
     *
     * @return 删除的文件数
     */
    @Audit(action = "system.backup.prune", targetType = "backup")
    public int pruneOld(int keep) {
        int k = keep <= 0 ? DEFAULT_KEEP : keep;
        List<Path> files = listDbFiles();
        if (files.size() <= k) {
            return 0;
        }
        int deleted = 0;
        for (int i = k; i < files.size(); i++) {
            try {
                Files.delete(files.get(i));
                deleted++;
            } catch (IOException e) {
                log.warn("轮转删除备份失败: {} ({})", files.get(i).getFileName(), e.toString());
            }
        }
        if (deleted > 0) {
            log.info("备份轮转: 保留 {} 份，删除 {} 份", k, deleted);
        }
        return deleted;
    }

    // ------------------------------------------------------------------
    // 读：列表 / 解析下载路径
    // // // ------------------------------------------------------------------

    /** 列出备份文件（按修改时间倒序）。 */
    public List<BackupFileVO> list() {
        PermissionService.require(PermKeys.SYSTEM_BACKUP, "无权限查看备份列表");
        List<BackupFileVO> out = new ArrayList<>();
        for (Path p : listDbFiles()) {
            BackupFileVO vo = new BackupFileVO();
            vo.setName(p.getFileName().toString());
            vo.setSize(safeSize(p));
            vo.setSizeText(humanSize(vo.getSize()));
            try {
                vo.setModifiedAt(OffsetDateTime.ofInstant(
                        Files.getLastModifiedTime(p).toInstant(), ZoneId.systemDefault()));
            } catch (IOException ignored) {
                // 修改时间取不到则留空
            }
            out.add(vo);
        }
        return out;
    }

    /**
     * 鉴权 + 校验后返回可供流式下载的真实路径。
     *
     * <p>供 {@code AdminBackupController} 下载接口使用。</p>
     */
    public Path resolveForDownload(String name) {
        PermissionService.require(PermKeys.SYSTEM_BACKUP, "无权限下载备份文件");
        return resolveExisting(name);
    }

    // ---------------------------------------------------------------- //
    // 文件数据备份
    // // ---------------------------------------------------------------- //

    /**
     * 一键文件数据备份（{@code system.backup}）—— rsync 硬链接增量快照。
     *
     * <p>生成一个完整快照目录（{@code files-YYYYMMDD-HHmmss} 或
     * {@code files-full-YYYYMMDD-HHmmss}），包含 problem / upload / myfiles /
     * attachments，可选是否包含 submissions（提交源码）。</p>
     *
     * <p>未变化的文件通过 {@code --link-dest} 硬链接到上一次<b>同类型</b>快照，
     * 不占额外磁盘；新增/修改的文件完整复制；删除的文件本次快照里没有但老快照仍保留。</p>
     */
    @Audit(action = "system.backup.files.create", targetType = "backup")
    public BackupResultVO filesBackup(boolean includeSubmissions) {
        PermissionService.require(PermKeys.SYSTEM_BACKUP, "无权限执行文件备份");
        ensureDir();
        Path storageRoot = storageProperties.rootPath();
        if (!Files.isDirectory(storageRoot)) {
            throw new IllegalStateException("存储根目录不存在: " + storageRoot);
        }

        // 快照目录名单
        List<String> dirs = filesDirs(storageRoot, includeSubmissions);
        if (dirs.isEmpty()) {
            throw new IllegalStateException("存储根目录下没有可备份的文件目录: " + storageRoot);
        }

        // 快照目录名（含类型前缀）
        String ts = OffsetDateTime.now().format(TS);
        String name = includeSubmissions ? "files-full-" + ts : "files-" + ts;
        Path snapshotDir = backupDir().resolve(name);
        if (Files.exists(snapshotDir)) {
            throw new IllegalStateException("快照目录已存在（同秒重复备份）: " + name);
        }

        // 进程级并发保护：同一时间只跑一个文件备份
        synchronized (FILES_BACKUP_LOCK) {
            return doFilesBackup0(storageRoot, dirs, includeSubmissions, name, snapshotDir);
        }
    }

    private BackupResultVO doFilesBackup0(Path storageRoot, List<String> dirs,
                                          boolean includeSubmissions,
                                          String name, Path snapshotDir) {
        // 先建临时目录，完成后再 rename 成正式名，
        // 避免半成品快照被 findLatestSnapshot 误认、也避免列表里出现不完整的快照
        Path tmpDir = backupDir().resolve(".tmp-" + name);
        try {
            Files.createDirectories(tmpDir);
        } catch (IOException e) {
            throw new IllegalStateException("创建临时快照目录失败: " + name, e);
        }

        // 找上一次同类型快照（用于 --link-dest）—— 只看正式快照，忽略 tmp/半成品
        Path prev = findLatestSnapshot(includeSubmissions, name);

        // 逐个源目录独立 rsync（link-dest 需指向对应子目录）
        try {
            for (String d : dirs) {
                Path srcDir = storageRoot.resolve(d);
                Path dstDir = tmpDir.resolve(d);
                Path linkDir = prev == null ? null : prev.resolve(d);
                rsyncInto(srcDir, dstDir, linkDir);
            }
            // 全部成功 → 原子改名成正式快照名
            Files.move(tmpDir, snapshotDir);
        } catch (RuntimeException | IOException e) {
            // 失败清理临时目录，避免脏数据
            deleteRecursively(tmpDir);
            if (e instanceof RuntimeException) {
                throw (RuntimeException) e;
            }
            throw new IllegalStateException("快照重命名失败: " + name, e);
        }

        long size = dirSize(snapshotDir);
        log.info("文件快照完成: {} ({} 字节, link-dest={})",
                name, size, prev == null ? "无" : prev.getFileName());
        return toResult(snapshotDir, name, size);
    }

    /** 组装本次备份包含的源目录名（存在的目录才纳入）。 */
    private List<String> filesDirs(Path storageRoot, boolean includeSubmissions) {
        List<String> dirs = new ArrayList<>();
        for (String d : DEFAULT_FILE_DIRS) {
            if (Files.isDirectory(storageRoot.resolve(d))) {
                dirs.add(d);
            }
        }
        if (includeSubmissions && Files.isDirectory(storageRoot.resolve(SUBMISSIONS_DIR))) {
            dirs.add(SUBMISSIONS_DIR);
        }
        return dirs;
    }

    /**
     * 把源目录 rsync 到快照目标目录（硬链接增量）。
     *
     * <p>{@code linkDir} 非空时加 {@code --link-dest}，未变化文件硬链接复用。</p>
     */
    private void rsyncInto(Path srcDir, Path dstDir, Path linkDir) {
        try {
            Files.createDirectories(dstDir);
        } catch (IOException e) {
            throw new IllegalStateException("创建快照子目录失败: " + dstDir, e);
        }
        List<String> cmd = new ArrayList<>();
        cmd.add("rsync");
        cmd.add("-a");
        cmd.add("--delete");
        if (linkDir != null && Files.isDirectory(linkDir)) {
            cmd.add("--link-dest=" + linkDir.toAbsolutePath().normalize());
        }
        // 源目录结尾加 /（复制内容而非目录本身）
        cmd.add(srcDir.toAbsolutePath().normalize() + "/");
        cmd.add(dstDir.toAbsolutePath().normalize() + "/");
        runProcess(cmd, null, "文件快照 rsync 失败", null, FILES_TIMEOUT_SECONDS);
    }

    /**
     * 查找最近一次<b>同类型</b>快照（用于 --link-dest）。
     *
     * @param includeSubmissions 本次是否为完整备份
     * @param excludeName        排除的快照目录名（本次刚创建的空目录）
     * @return 最近同类型快照目录；无则返回 {@code null}
     */
    private Path findLatestSnapshot(boolean includeSubmissions, String excludeName) {
        List<Path> all = listSnapshotDirs();
        for (Path p : all) {
            String n = p.getFileName().toString();
            if (n.equals(excludeName)) {
                continue;
            }
            boolean isFull = isFullSnapshotName(n);
            if (isFull == includeSubmissions) {
                return p;
            }
        }
        return null;
    }

    /** 快照目录名是否为完整备份（含 submissions）。 */
    static boolean isFullSnapshotName(String name) {
        return name != null && name.startsWith("files-full-");
    }

    /** 列出备份目录下的所有合法快照目录（按名倒序 = 时间倒序）。 */
    private List<Path> listSnapshotDirs() {
        List<Path> out = new ArrayList<>();
        if (!Files.isDirectory(backupDir())) {
            return out;
        }
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(backupDir(), "files*")) {
            for (Path p : ds) {
                if (isValidFilesBackupName(p.getFileName().toString())
                        && Files.isDirectory(p, LinkOption.NOFOLLOW_LINKS)) {
                    out.add(p);
                }
            }
        } catch (IOException e) {
            log.warn("列举快照目录失败: {}", e.toString());
            return out;
        }
        out.sort(Comparator.comparing((Path p) -> p.getFileName().toString(),
                Comparator.reverseOrder()));
        return out;
    }

    /** 列出文件备份快照目录（按名倒序 = 时间倒序）。 */
    public List<BackupFileVO> filesList() {
        PermissionService.require(PermKeys.SYSTEM_BACKUP, "无权限查看文件备份列表");
        List<BackupFileVO> out = new ArrayList<>();
        for (Path p : listSnapshotDirs()) {
            BackupFileVO vo = new BackupFileVO();
            vo.setName(p.getFileName().toString());
            long size = dirSize(p);
            vo.setSize(size);
            vo.setSizeText(humanSize(size));
            try {
                vo.setModifiedAt(OffsetDateTime.ofInstant(
                        Files.getLastModifiedTime(p).toInstant(), ZoneId.systemDefault()));
            } catch (IOException ignored) {
                // 修改时间取不到则留空
            }
            out.add(vo);
        }
        return out;
    }

    /** 文件备份汇总：快照数、总占用等。 */
    public com.ojtime.web.backup.dto.BackupSummaryVO filesSummary() {
        PermissionService.require(PermKeys.SYSTEM_BACKUP, "无权限查看文件备份汇总");
        List<Path> dirs = listSnapshotDirs();
        com.ojtime.web.backup.dto.BackupSummaryVO vo =
                new com.ojtime.web.backup.dto.BackupSummaryVO();
        vo.setCount(dirs.size());
        int lite = 0, full = 0;
        for (Path p : dirs) {
            String n = p.getFileName().toString();
            if (n.contains("-full-")) full++;
            else lite++;
        }
        vo.setLiteCount(lite);
        vo.setFullCount(full);
        // 总实际占用：du -shc 合计（硬链接共享只算一次）
        long total = 0L;
        if (!dirs.isEmpty()) {
            total = totalSize(dirs);
        }
        vo.setTotalBytes(total);
        vo.setTotalSizeText(humanSize(total));
        return vo;
    }

    /** 删除文件备份快照目录（{@code system.backup}）。硬链接机制保证删本次不影响其他快照。 */
    @Audit(action = "system.backup.files.delete", targetType = "backup", idArg = 0)
    public void filesDelete(String name) {
        PermissionService.require(PermKeys.SYSTEM_BACKUP, "无权限删除文件备份");
        Path p = resolveExistingFiles(name);
        deleteRecursively(p);
        log.info("删除文件快照: {}", name);
    }

    /**
     * 鉴权 + 校验后返回可供流式打包下载的快照目录路径（文件备份）。
     *
     * <p>快照是目录，下载时由 Controller 实时 {@code tar.gz} 打包。</p>
     */
    public Path filesResolveForDownload(String name) {
        PermissionService.require(PermKeys.SYSTEM_BACKUP, "无权限下载文件备份");
        return resolveExistingFiles(name);
    }

    /**
     * 恢复文件数据（{@code system.backup} + <b>仅站点所有者</b>）—— rsync 反向同步。
     *
     * <p>流程：权限校验 → 所有者校验 → 快照名校验 → 站点名二次确认 →
     * <b>自动把现有目录重命名加 .bak 后缀</b> → 逐个源目录 rsync 回 storage root。</p>
     *
     * <p>精简快照（不含 submissions）不动现有 submissions；
     * 完整快照才一并恢复 submissions。</p>
     */
    @Audit(action = "system.backup.files.restore", targetType = "backup", idArg = 0)
    public BackupResultVO filesRestore(String name, String confirm) {
        CurrentUser cu = PermissionService.require(PermKeys.SYSTEM_BACKUP, "无权限执行文件恢复");
        if (!permissionResolver.isProtected(cu.id())) {
            throw new AccessDeniedException("仅站点所有者/系统账号可执行文件恢复");
        }
        Path src = resolveExistingFiles(name);
        String siteName = currentSiteName();
        if (confirm == null || !confirm.trim().equalsIgnoreCase(siteName)) {
            throw new IllegalArgumentException("二次确认失败：请输入当前站点名「" + siteName + "」以确认恢复");
        }

        Path storageRoot = storageProperties.rootPath();
        if (!Files.isDirectory(storageRoot)) {
            throw new IllegalStateException("存储根目录不存在: " + storageRoot);
        }

        boolean isFull = isFullSnapshotName(name);
        // 要恢复的目录 = 快照里实际存在的目录（精简快照不含 submissions）
        List<String> dirs = new ArrayList<>();
        for (String d : DEFAULT_FILE_DIRS) {
            if (Files.isDirectory(src.resolve(d))) {
                dirs.add(d);
            }
        }
        if (isFull && Files.isDirectory(src.resolve(SUBMISSIONS_DIR))) {
            dirs.add(SUBMISSIONS_DIR);
        }
        if (dirs.isEmpty()) {
            throw new IllegalStateException("快照内没有可恢复的目录: " + name);
        }

        // 1) 恢复前先把现有目录重命名加 .bak-时间戳 后缀（应急回滚）
        String ts = OffsetDateTime.now().format(TS);
        for (String d : dirs) {
            Path dir = storageRoot.resolve(d);
            if (Files.exists(dir)) {
                Path bak = storageRoot.resolve(d + ".bak-" + ts);
                try {
                    Files.move(dir, bak);
                    log.info("恢复前重命名目录: {} -> {}", d, bak.getFileName());
                } catch (IOException e) {
                    throw new IllegalStateException("应急备份失败（已中止恢复）：无法重命名 " + d, e);
                }
            }
        }

        // 2) 逐个目录 rsync 回 storage root
        for (String d : dirs) {
            Path srcDir = src.resolve(d);
            Path dstDir = storageRoot.resolve(d);
            try {
                Files.createDirectories(dstDir);
            } catch (IOException e) {
                throw new IllegalStateException("恢复失败：无法创建目录 " + d, e);
            }
            List<String> cmd = new ArrayList<>(List.of(
                    "rsync", "-a", "--delete",
                    srcDir.toAbsolutePath().normalize() + "/",
                    dstDir.toAbsolutePath().normalize() + "/"));
            runProcess(cmd, null, "文件恢复 rsync 失败", null, FILES_TIMEOUT_SECONDS);
        }
        log.warn("文件数据已从快照恢复: {}", name);

        long size = dirSize(src);
        return toResult(src, name, size);
    }

    // ------------------------------------------------------------------
    // 文件名校验 / 路径解析（防目录穿越）
    // // ------------------------------------------------------------------

    /** 数据库备份文件名是否满足白名单。 */
    static boolean isValidBackupName(String name) {
        return name != null && NAME_PATTERN.matcher(name).matches();
    }

    /** 文件备份快照目录名是否满足白名单。 */
    static boolean isValidFilesBackupName(String name) {
        return name != null && FILES_NAME_PATTERN.matcher(name).matches();
    }

    /**
     * 校验数据库备份文件名并返回备份目录下的真实路径：
     * <ul>
     *   <li>不满足白名单 → 400（{@link IllegalArgumentException}）；</li>
     *   <li>解析后不在备份目录内（含 {@code ..} / 绝对路径）→ 400；</li>
     *   <li>不是常规文件（含符号链接）→ 404（{@link ResourceNotFoundException}）。</li>
     * </ul>
     */
    Path resolveExisting(String name) {
        if (!isValidBackupName(name)) {
            throw new IllegalArgumentException("非法的备份文件名");
        }
        Path candidate = backupDir().resolve(name).normalize();
        if (!candidate.getParent().equals(backupDir()) || !candidate.startsWith(backupDir())) {
            throw new IllegalArgumentException("非法的备份文件名");
        }
        if (!Files.isRegularFile(candidate, LinkOption.NOFOLLOW_LINKS)) {
            throw new ResourceNotFoundException("备份文件不存在: " + name);
        }
        return candidate;
    }

    /** 文件备份专用：校验快照目录名并返回真实路径（防穿越）。 */
    Path resolveExistingFiles(String name) {
        if (!isValidFilesBackupName(name)) {
            throw new IllegalArgumentException("非法的文件备份名");
        }
        Path candidate = backupDir().resolve(name).normalize();
        if (!candidate.getParent().equals(backupDir()) || !candidate.startsWith(backupDir())) {
            throw new IllegalArgumentException("非法的文件备份名");
        }
        if (!Files.isDirectory(candidate, LinkOption.NOFOLLOW_LINKS)) {
            throw new ResourceNotFoundException("文件备份不存在: " + name);
        }
        return candidate;
    }

    // ------------------------------------------------------------------
    // 内部
    // // ------------------------------------------------------------------

    private void ensureDir() {
        try {
            if (!Files.isDirectory(backupDir())) {
                Files.createDirectories(backupDir());
            }
        } catch (IOException e) {
            throw new IllegalStateException("创建备份目录失败: " + backupDir(), e);
        }
    }

    /** 备份目录下的合法 {@code .dump} 文件（按修改时间倒序、同名时按名倒序）。 */
    private List<Path> listDbFiles() {
        List<Path> out = new ArrayList<>();
        if (!Files.isDirectory(backupDir())) {
            return out;
        }
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(backupDir(), "*.dump")) {
            for (Path p : ds) {
                if (isValidBackupName(p.getFileName().toString())
                        && Files.isRegularFile(p, LinkOption.NOFOLLOW_LINKS)) {
                    out.add(p);
                }
            }
        } catch (IOException e) {
            log.warn("列举备份目录失败: {}", e.toString());
            return out;
        }
        out.sort(Comparator.comparingLong((Path p) -> {
            try {
                return -Files.getLastModifiedTime(p).toMillis();
            } catch (IOException e) {
                return 0L;
            }
        }).thenComparing(p -> p.getFileName().toString(), Comparator.reverseOrder()));
        return out;
    }

    /**
     * 快照目录实际占用大小（字节）。
     *
     * <p>用 {@code du -sb} 统计：硬链接共享的块只算一次，反映真实磁盘占用。
     * du 失败/超时则回退 0（前端显示空）。</p>
     */
    private long dirSize(Path dir) {
        try {
            String out = runProcessCapture(
                    List.of("du", "-sb", dir.toAbsolutePath().normalize().toString()),
                    "", 60L);
            String first = out == null ? null : out.trim().lines().findFirst().orElse("");
            if (first != null && !first.isBlank()) {
                int tab = first.indexOf('\t');
                String numPart = tab >= 0 ? first.substring(0, tab) : first.split("\\s+")[0];
                return Long.parseLong(numPart.trim());
            }
        } catch (Exception e) {
            log.warn("du 计算目录大小失败: {} ({})", dir, e.toString());
        }
        return 0L;
    }

    /**
     * 多个快照目录的总实际占用（du -scb 合计，硬链接共享的文件只算一次）。
     * 失败回退 0。
     */
    private long totalSize(List<Path> dirs) {
        if (dirs == null || dirs.isEmpty()) return 0L;
        try {
            List<String> cmd = new ArrayList<>();
            cmd.add("du");
            cmd.add("-scb");
            for (Path p : dirs) {
                cmd.add(p.toAbsolutePath().normalize().toString());
            }
            String out = runProcessCapture(cmd, "", 120L);
            if (out == null || out.isBlank()) return 0L;
            // du -scb 最后一行是 total
            String last = out.trim().lines().reduce((a, b) -> b).orElse("");
            if (last.isBlank()) return 0L;
            int tab = last.indexOf('\t');
            String numPart = tab >= 0 ? last.substring(0, tab) : last.split("\\s+")[0];
            return Long.parseLong(numPart.trim());
        } catch (Exception e) {
            log.warn("du 计算总占用失败: {}", e.toString());
            return 0L;
        }
    }

    /** 递归删除目录（仅供白名单内的快照目录使用）。 */
    private void deleteRecursively(Path dir) {
        if (dir == null || !Files.exists(dir, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        try (var stream = Files.walk(dir)) {
            stream.sorted(Comparator.reverseOrder()).forEach(p -> {
                try {
                    Files.deleteIfExists(p);
                } catch (IOException e) {
                    throw new IllegalStateException("删除失败: " + p, e);
                }
            });
        } catch (IOException e) {
            throw new IllegalStateException("删除文件快照失败: " + e.getMessage(), e);
        }
    }

    private BackupResultVO toResult(Path p, String name) {
        return toResult(p, name, safeSize(p));
    }

    private BackupResultVO toResult(Path p, String name, long size) {
        BackupResultVO vo = new BackupResultVO();
        vo.setName(name);
        vo.setSize(size);
        vo.setSizeText(humanSize(size));
        try {
            vo.setCreatedAt(OffsetDateTime.ofInstant(
                    Files.getLastModifiedTime(p).toInstant(), ZoneId.systemDefault()));
        } catch (IOException ignored) {
            vo.setCreatedAt(OffsetDateTime.now());
        }
        return vo;
    }

    private static long safeSize(Path p) {
        try {
            return Files.size(p);
        } catch (IOException e) {
            return 0L;
        }
    }

    /** 人类可读大小。 */
    static String humanSize(long bytes) {
        if (bytes < 1024) {
            return bytes + " B";
        }
        double kb = bytes / 1024.0;
        if (kb < 1024) {
            return String.format("%.1f KB", kb);
        }
        double mb = kb / 1024.0;
        if (mb < 1024) {
            return String.format("%.1f MB", mb);
        }
        return String.format("%.2f GB", mb / 1024.0);
    }

    /** 站点名（用于恢复二次确认）；缺省回退 {@code OJTime}。 */
    private String currentSiteName() {
        try {
            String v = settingService.getRaw("site.name");
            if (v != null && !v.isBlank()) {
                return v.trim();
            }
        } catch (Exception ignored) {
            // 设置读取失败 → 回退默认名
        }
        return "OJTime";
    }

    /** 解析数据库连接信息（从现有 Hikari DataSource；密码绝不落日志）。 */
    private DbTarget resolveDbTarget() {
        if (!(dataSource instanceof HikariDataSource h)) {
            throw new IllegalStateException(
                    "不支持的 DataSource 类型（需 Hikari）: "
                            + (dataSource == null ? "null" : dataSource.getClass().getName()));
        }
        String url = h.getJdbcUrl();
        if (url == null || !url.startsWith("jdbc:postgresql:") || !url.contains("//")) {
            throw new IllegalStateException("无法解析数据库连接串");
        }
        String rest = url.substring(url.indexOf("//") + 2);
        int slash = rest.indexOf('/');
        String hostPort = slash >= 0 ? rest.substring(0, slash) : rest;
        String dbPart = slash >= 0 ? rest.substring(slash + 1) : "";
        int q = dbPart.indexOf('?');
        if (q >= 0) {
            dbPart = dbPart.substring(0, q);
        }
        String host = hostPort;
        int port = 5432;
        int colon = hostPort.lastIndexOf(':');
        if (colon >= 0 && colon < hostPort.length() - 1) {
            host = hostPort.substring(0, colon);
            try {
                port = Integer.parseInt(hostPort.substring(colon + 1));
            } catch (NumberFormatException e) {
                port = 5432;
            }
        }
        String user = h.getUsername() == null ? "ojtime" : h.getUsername();
        String pwd = h.getPassword();
        if (pwd == null || pwd.isBlank()) {
            pwd = System.getenv("OJTIME_DB_PASSWORD");
        }
        if (host.isBlank() || dbPart.isBlank()) {
            throw new IllegalStateException("无法解析数据库连接串");
        }
        return new DbTarget(host, port, dbPart, user, pwd);
    }

    /**
     * 同步执行外部命令（通用版）。
     *
     * <p>密码经 {@code PGPASSWORD} 环境变量传入（pg 命令专用），<b>不进命令行</b>；
     * 输出收集有上限；超时强杀。失败时抛 {@link IllegalStateException}。</p>
     *
     * @param cmd        命令及参数
     * @param password   PGPASSWORD（pg 命令专用；非 pg 传 null）
     * @param failPrefix 失败消息前缀
     * @param workDir    工作目录（null 表示默认）
     * @param timeoutSec 超时秒数
     */
    private void runProcess(List<String> cmd, String password, String failPrefix,
                            File workDir, long timeoutSec) {
        ProcessBuilder pb = new ProcessBuilder(cmd);
        pb.redirectErrorStream(true);
        if (workDir != null) {
            pb.directory(workDir);
        }
        if (password != null && !password.isBlank()) {
            pb.environment().put("PGPASSWORD", password);
        }
        Process process;
        try {
            process = pb.start();
        } catch (IOException e) {
            throw new IllegalStateException(failPrefix + "：无法启动 " + cmd.get(0)
                    + "（是否已安装对应工具？）", e);
        }
        StringBuilder output = new StringBuilder();
        Thread reader = new Thread(() -> {
            try (BufferedReader r = new BufferedReader(
                    new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) {
                    if (output.length() < MAX_PROC_OUTPUT) {
                        output.append(line).append('\n');
                    }
                }
            } catch (IOException ignored) {
                // 读取中断不影响退出码判定
            }
        }, "backup-proc-reader");
        reader.setDaemon(true);
        reader.start();

        boolean finished;
        try {
            finished = process.waitFor(timeoutSec, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            process.destroyForcibly();
            throw new IllegalStateException(failPrefix + "：被中断");
        }
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException(failPrefix + "：超时（>" + timeoutSec + " 秒）");
        }
        try {
            reader.join(2000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        int code = process.exitValue();
        if (code != 0) {
            String brief = output.length() > 600 ? output.substring(0, 600) + "…" : output.toString();
            log.warn("命令失败 exit={} cmd={} out={}", code, cmd.get(0), brief);
            throw new IllegalStateException(failPrefix + "（退出码 " + code + "）：" + brief.trim());
        }
    }

    /**
     * 执行外部命令并返回标准输出（用于 du 等需读取结果的场景）。
     *
     * <p>失败不抛异常，返回收集到的输出（可能为空）；超时强杀。
     * 命令本身不存在时返回空串。</p>
     */
    private String runProcessCapture(List<String> cmd, String password, long timeoutSec) {
        ProcessBuilder pb = new ProcessBuilder(cmd);
        pb.redirectErrorStream(true);
        if (password != null && !password.isBlank()) {
            pb.environment().put("PGPASSWORD", password);
        }
        Process process;
        try {
            process = pb.start();
        } catch (IOException e) {
            return "";
        }
        StringBuilder output = new StringBuilder();
        Thread reader = new Thread(() -> {
            try (BufferedReader r = new BufferedReader(
                    new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) {
                    if (output.length() < MAX_PROC_OUTPUT) {
                        output.append(line).append('\n');
                    }
                }
            } catch (IOException ignored) {
                // 忽略
            }
        }, "backup-proc-capture");
        reader.setDaemon(true);
        reader.start();
        try {
            if (!process.waitFor(timeoutSec, TimeUnit.SECONDS)) {
                process.destroyForcibly();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            process.destroyForcibly();
        }
        try {
            reader.join(1000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return output.toString();
    }

    /** 数据库连接目标（内部使用；密码不序列化 / 不打印）。 */
    private record DbTarget(String host, int port, String db, String user, String password) {
    }
}
