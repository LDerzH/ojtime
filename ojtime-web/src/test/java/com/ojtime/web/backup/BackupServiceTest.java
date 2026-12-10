package com.ojtime.web.backup;

import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.backup.dto.BackupFileVO;
import com.ojtime.web.common.ResourceNotFoundException;
import com.ojtime.web.config.StorageProperties;
import com.ojtime.web.role.RolePermissionResolver;
import com.ojtime.web.setting.SystemSettingService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import javax.sql.DataSource;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * {@link BackupService} 测试（阶段100，Mockito）。
 *
 * <p>覆盖：备份文件名白名单 / 防目录穿越校验、恢复「仅站点所有者」、
 * 恢复二次确认（站点名）、列表。</p>
 */
class BackupServiceTest {

    @TempDir
    Path tempDir;

    private DataSource dataSource;
    private SystemSettingService settingService;
    private RolePermissionResolver resolver;
    private StorageProperties storageProperties;
    private BackupService service;

    @BeforeEach
    void setUp() {
        dataSource = mock(DataSource.class);
        settingService = mock(SystemSettingService.class);
        resolver = mock(RolePermissionResolver.class);
        storageProperties = mock(StorageProperties.class);
        service = new BackupService(dataSource, settingService, resolver, storageProperties);
        when(settingService.getRaw(eq("backup.dir"))).thenReturn(tempDir.toString());
        when(storageProperties.rootPath()).thenReturn(tempDir);
        login(admin());
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private static CurrentUser admin() {
        return new CurrentUser(1L, "admin", 100, 0, Set.of(PermKeys.SYSTEM_BACKUP));
    }

    private static void login(CurrentUser cu) {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(cu, null, List.of()));
    }

    // ------------------------------------------------------------------
    // 数据库备份 - 文件名校验
    // ------------------------------------------------------------------

    @Test
    void 合法文件名通过白名单() {
        assertTrue(BackupService.isValidBackupName("ojtime-20260930-031500.dump"));
    }

    @Test
    void 非法文件名被拒() {
        assertFalse(BackupService.isValidBackupName(null));
        assertFalse(BackupService.isValidBackupName(""));
        assertFalse(BackupService.isValidBackupName("../etc/passwd"));
        assertFalse(BackupService.isValidBackupName("ojtime-20260930-031500.sql"));
        assertFalse(BackupService.isValidBackupName("ojtime-2026093-031500.dump"));
        assertFalse(BackupService.isValidBackupName("/etc/ojtime-20260930-031500.dump"));
        assertFalse(BackupService.isValidBackupName("ojtime-20260930-031500.dump/../../x"));
    }

    @Test
    void 路径穿越文件名解析被拒() {
        assertThrows(IllegalArgumentException.class, () -> service.resolveExisting("../evil.dump"));
        assertThrows(IllegalArgumentException.class, () -> service.resolveExisting("ojtime-20260930-031500.dump/../../x"));
        assertThrows(IllegalArgumentException.class, () -> service.resolveExisting("ojtime-20260101-010101.dump.bak"));
    }

    @Test
    void 合法文件解析到备份目录内() throws IOException {
        String name = "ojtime-20260930-031500.dump";
        Path f = tempDir.resolve(name);
        Files.writeString(f, "dump-bytes");
        Path resolved = service.resolveExisting(name);
        assertEquals(f, resolved);
        assertTrue(resolved.startsWith(tempDir));
    }

    @Test
    void 不存在的合法文件报404() {
        assertThrows(ResourceNotFoundException.class,
                () -> service.resolveExisting("ojtime-20260930-031500.dump"));
    }

    // ------------------------------------------------------------------
    // 文件备份 - 文件名校验
    // ------------------------------------------------------------------

    @Test
    void 文件备份_合法文件名通过白名单() {
        assertTrue(BackupService.isValidFilesBackupName("files-20260930-031500"));
        assertTrue(BackupService.isValidFilesBackupName("files-full-20260930-031500"));
    }

    @Test
    void 文件备份_非法文件名被拒() {
        assertFalse(BackupService.isValidFilesBackupName(null));
        assertFalse(BackupService.isValidFilesBackupName(""));
        assertFalse(BackupService.isValidFilesBackupName("../etc/passwd"));
        assertFalse(BackupService.isValidFilesBackupName("files-20260930-031500.tar.gz"));
        assertFalse(BackupService.isValidFilesBackupName("ojtime-files-20260930-031500"));
        assertFalse(BackupService.isValidFilesBackupName("files-full-2026093-031500"));
        assertFalse(BackupService.isValidFilesBackupName("/etc/files-20260930-031500"));
        assertFalse(BackupService.isValidFilesBackupName("files-20260930-031500/../../x"));
    }

    @Test
    void 文件备份_路径穿越被拒() {
        assertThrows(IllegalArgumentException.class, () -> service.resolveExistingFiles("../evil"));
        assertThrows(IllegalArgumentException.class, () -> service.resolveExistingFiles("files-20260930-031500/../../x"));
    }

    // ------------------------------------------------------------------
    // 恢复：仅站点所有者
    // ------------------------------------------------------------------

    @Test
    void 恢复_非所有者被拒403() throws IOException {
        String name = "ojtime-20260930-031500.dump";
        Files.writeString(tempDir.resolve(name), "x");
        when(resolver.isProtected(1L)).thenReturn(false);

        assertThrows(AccessDeniedException.class, () -> service.restore(name, "OJTime"));
    }

    @Test
    void 恢复_站点名不匹配被拒() throws IOException {
        String name = "ojtime-20260930-031500.dump";
        Files.writeString(tempDir.resolve(name), "x");
        when(resolver.isProtected(1L)).thenReturn(true);
        when(settingService.getRaw(eq("site.name"))).thenReturn("OJTime");

        assertThrows(IllegalArgumentException.class, () -> service.restore(name, "WRONG"));
        assertThrows(IllegalArgumentException.class, () -> service.restore(name, null));
    }

    // ------------------------------------------------------------------
    // 列表
    // ------------------------------------------------------------------

    @Test
    void 列表只含合法命名的备份文件() throws IOException {
        Files.writeString(tempDir.resolve("ojtime-20260930-031500.dump"), "a");
        Files.writeString(tempDir.resolve("ojtime-20260929-031500.dump"), "bb");
        Files.writeString(tempDir.resolve("notes.txt"), "ignore");

        List<BackupFileVO> list = service.list();
        assertEquals(2, list.size());
        assertTrue(list.stream().allMatch(v -> v.getName().endsWith(".dump")));
    }

    @Test
    void 文件备份列表只含合法命名的快照目录() throws IOException {
        Files.createDirectory(tempDir.resolve("files-20260930-031500"));
        Files.createDirectory(tempDir.resolve("files-full-20260929-031500"));
        Files.writeString(tempDir.resolve("ojtime-20260930-031500.dump"), "ignore");
        Files.writeString(tempDir.resolve("notes.txt"), "ignore");
        // 同名文件（非法目录）不应计入
        Files.writeString(tempDir.resolve("files-20260928-031500"), "not-a-dir");

        List<BackupFileVO> list = service.filesList();
        assertEquals(2, list.size());
        assertTrue(list.stream().allMatch(v -> v.getName().startsWith("files-")));
    }

    // ------------------------------------------------------------------
    // 其他
    // ------------------------------------------------------------------

    @Test
    void 人类可读大小() {
        assertEquals("512 B", BackupService.humanSize(512));
        assertEquals("1.0 KB", BackupService.humanSize(1024));
        assertEquals("1.0 MB", BackupService.humanSize(1024 * 1024));
    }

    @Test
    void 无权限调用被拒() {
        login(new CurrentUser(2L, "stu", 0, 0, Set.of()));
        assertThrows(AccessDeniedException.class, () -> service.list());
        assertThrows(AccessDeniedException.class, () -> service.backup());
        assertThrows(AccessDeniedException.class, () -> service.filesList());
        assertThrows(AccessDeniedException.class, () -> service.filesBackup(false));
    }

    @Test
    void 防穿越校验不接触数据源连接() throws Exception {
        // 防御性：任何调用都不应构造目录外的路径，也不应触及数据库连接
        assertThrows(IllegalArgumentException.class, () -> service.resolveExisting(".."));
        assertThrows(IllegalArgumentException.class, () -> service.resolveExisting("."));
        org.mockito.Mockito.verify(dataSource, org.mockito.Mockito.never()).getConnection();
    }
}
