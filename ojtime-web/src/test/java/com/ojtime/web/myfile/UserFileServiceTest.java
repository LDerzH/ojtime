package com.ojtime.web.myfile;

import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.config.StorageProperties;
import com.ojtime.web.myfile.config.MyFileSettings;
import com.ojtime.web.myfile.dto.UserFileUploadVO;
import com.ojtime.web.myfile.dto.UserFileVO;
import com.ojtime.web.myfile.entity.UserFile;
import com.ojtime.web.myfile.mapper.UserFileMapper;
import com.ojtime.web.myfile.service.UserFileService;
import com.ojtime.web.myfile.service.UserFileStorageService;
import com.ojtime.web.setting.SystemSettingService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * {@link UserFileService} 业务单测（136）：白名单 / 黑名单 / 双扩展名 / 魔数 / 配额边界 /
 * 去重 / 落盘原样 / 越权 / 开关。
 *
 * <p>用内存假 mapper + 真实 {@link UserFileStorageService}（{@link TempDir}）驱动，不依赖数据库。</p>
 */
class UserFileServiceTest {

    @TempDir
    Path tmp;

    private final Map<Long, UserFile> byId = new LinkedHashMap<>();
    private long seq = 1;

    private UserFileMapper mapper;
    private UserFileStorageService storage;

    @BeforeEach
    void setUp() {
        byId.clear();
        seq = 1;
        mapper = mock(UserFileMapper.class);
        when(mapper.selectById(any())).thenAnswer(inv -> byId.get(toLong(inv.getArgument(0))));
        when(mapper.selectAliveByOwnerAndHash(any(), anyString())).thenAnswer(inv -> {
            Long owner = inv.getArgument(0, Long.class);
            String hash = inv.getArgument(1, String.class);
            return byId.values().stream()
                    .filter(f -> !Boolean.TRUE.equals(f.getDeleted()))
                    .filter(f -> f.getOwnerId() != null && f.getOwnerId().equals(owner))
                    .filter(f -> hash.equals(f.getHash()))
                    .findFirst().orElse(null);
        });
        when(mapper.sumSizeByOwner(anyLong())).thenAnswer(inv -> {
            long owner = inv.getArgument(0, Long.class);
            return byId.values().stream()
                    .filter(f -> !Boolean.TRUE.equals(f.getDeleted()))
                    .filter(f -> f.getOwnerId() != null && f.getOwnerId() == owner)
                    .mapToLong(f -> f.getSizeBytes() == null ? 0 : f.getSizeBytes())
                    .sum();
        });
        when(mapper.insert(any(UserFile.class))).thenAnswer(inv -> {
            UserFile f = inv.getArgument(0, UserFile.class);
            f.setId(seq++);
            if (f.getCreatedAt() == null) {
                f.setCreatedAt(OffsetDateTime.now());
            }
            byId.put(f.getId(), f);
            return 1;
        });
        when(mapper.updateById(any(UserFile.class))).thenAnswer(inv -> {
            UserFile f = inv.getArgument(0, UserFile.class);
            byId.put(f.getId(), f);
            return 1;
        });

        StorageProperties sp = new StorageProperties();
        sp.setRoot(tmp.toString());
        storage = new UserFileStorageService(sp);
    }

    private static Long toLong(Object o) {
        return o == null ? null : ((Number) o).longValue();
    }

    private UserFileService service(Map<String, String> overrides) {
        return new UserFileService(mapper, storage, settings(overrides));
    }

    private static MyFileSettings settings(Map<String, String> overrides) {
        Map<String, String> vals = new HashMap<>();
        vals.put("myfile.enabled", "true");
        vals.put("myfile.maxSizeMb", "20");
        vals.put("myfile.quotaPerUserMb", "500");
        vals.put("myfile.allowedExt",
                "pdf,zip,doc,docx,ppt,pptx,xls,xlsx,txt,md,cpp,c,h,hpp,py,java,js,ts,html,css,json,csv,7z,rar");
        vals.put("myfile.ratePerMinute", "20");
        vals.put("myfile.minFreeMb", "0");
        if (overrides != null) {
            vals.putAll(overrides);
        }
        SystemSettingService svc = mock(SystemSettingService.class);
        when(svc.getRaw(anyString())).thenAnswer(inv -> vals.getOrDefault(inv.getArgument(0, String.class), ""));
        return new MyFileSettings(svc);
    }

    private static MultipartFile multipart(String name, byte[] content) {
        return new MockMultipartFile("file", name, "application/octet-stream", content);
    }

    private static byte[] pdf(String body) {
        return ("%PDF-1.7\n" + body).getBytes(StandardCharsets.ISO_8859_1);
    }

    private long countStoredFiles() throws IOException {
        Path root = tmp.resolve("myfiles");
        if (!Files.exists(root)) {
            return 0;
        }
        try (Stream<Path> s = Files.walk(root)) {
            return s.filter(Files::isRegularFile).count();
        }
    }

    private static CurrentUser user(long id, String... perms) {
        return new CurrentUser(id, "u" + id, 0, 0, Set.of(perms));
    }

    // ---------------- 正常上传 ----------------

    @Test
    void 上传PDF成功且原样落盘() throws Exception {
        byte[] content = pdf("hello 136 我的文件");
        UserFileUploadVO vo = service(null).upload(1L, multipart("报告.pdf", content));
        assertNotNull(vo.getId());
        assertEquals("报告.pdf", vo.getFileName());
        assertEquals(Boolean.FALSE, vo.getDeduped());
        assertEquals(1, countStoredFiles());
        // 落盘字节 == 上传字节（证明未重编码）
        UserFile f = byId.get(vo.getId());
        assertArrayEquals(content, Files.readAllBytes(storage.rootDir().resolve(f.getStoragePath())));
    }

    @Test
    void 上传文本与代码文件成功() {
        assertNotNull(service(null).upload(1L, multipart("a.txt", "hi".getBytes(StandardCharsets.UTF_8))).getId());
        assertNotNull(service(null).upload(1L, multipart("main.cpp", "#include <x>".getBytes(StandardCharsets.UTF_8))).getId());
    }

    // ---------------- 拒绝类 ----------------

    @Test
    void 开关关闭返回400() {
        Map<String, String> o = new HashMap<>();
        o.put("myfile.enabled", "false");
        assertTrue(assertThrows(IllegalArgumentException.class,
                () -> service(o).upload(1L, multipart("a.pdf", pdf("x")))).getMessage().contains("已关闭"));
    }

    @Test
    void 超过单文件上限返回400() {
        Map<String, String> o = new HashMap<>();
        o.put("myfile.maxSizeMb", "1");
        assertTrue(assertThrows(IllegalArgumentException.class,
                () -> service(o).upload(1L, multipart("a.pdf", new byte[2 * 1024 * 1024]))).getMessage().contains("上限"));
    }

    @Test
    void 危险扩展名现可上传_全类型放开() {
        // 全类型放开后，exe 等危险扩展名也可上传（安全靠 attachment+nosniff+hash命名）
        UserFileUploadVO vo = service(null).upload(1L, multipart("virus.exe", new byte[8]));
        assertNotNull(vo.getId());
        assertEquals("exe", vo.getExt());
    }

    @Test
    void 双扩展名现可上传_全类型放开() {
        // 全类型放开后，双扩展名不再拦截
        UserFileUploadVO vo = service(null).upload(1L, multipart("evil.php.pdf", pdf("x")));
        assertNotNull(vo.getId());
        assertEquals("pdf", vo.getExt());
    }

    @Test
    void 路径分隔符被拒() {
        assertTrue(assertThrows(IllegalArgumentException.class,
                () -> service(null).upload(1L, multipart("a/b.pdf", pdf("x")))).getMessage().contains("路径分隔符"));
    }

    @Test
    void 任意扩展名均可上传_全类型放开() {
        // 全类型放开后，白名单外的扩展名也可上传
        UserFileUploadVO vo = service(null).upload(1L, multipart("a.xyz", new byte[8]));
        assertNotNull(vo.getId());
        assertEquals("xyz", vo.getExt());
    }

    @Test
    void 魔数不符现可上传_全类型放开() {
        // 全类型放开后，不再做魔数嗅探（zip 内容改名 .pdf 也能上传）
        UserFileUploadVO vo = service(null).upload(1L, multipart("evil.pdf", new byte[]{0x50, 0x4B, 0x03, 0x04, 0, 0}));
        assertNotNull(vo.getId());
        assertEquals("pdf", vo.getExt());
    }

    @Test
    void 超过配额返回400() throws Exception {
        // 该用户已用满 1MB
        UserFile used = new UserFile();
        used.setId(seq++);
        used.setOwnerId(7L);
        used.setHash("0".repeat(64));
        used.setSizeBytes(1024L * 1024L);
        used.setDeleted(false);
        used.setCreatedAt(OffsetDateTime.now());
        byId.put(used.getId(), used);

        Map<String, String> o = new HashMap<>();
        o.put("myfile.quotaPerUserMb", "1");
        assertTrue(assertThrows(IllegalArgumentException.class,
                () -> service(o).upload(7L, multipart("a.pdf", pdf("x")))).getMessage().contains("配额"));
    }

    @Test
    void 配额边界恰好等于可通过超出则拒() {
        Map<String, String> o = new HashMap<>();
        o.put("myfile.quotaPerUserMb", "1");
        o.put("myfile.maxSizeMb", "20");
        // 恰好 1MB（含 %PDF 头）→ 通过（used + size == quota 不超）
        byte[] oneMb = new byte[1024 * 1024];
        byte[] head = "%PDF".getBytes(StandardCharsets.ISO_8859_1);
        System.arraycopy(head, 0, oneMb, 0, head.length);
        UserFileUploadVO vo = service(o).upload(8L, multipart("a.pdf", oneMb));
        assertNotNull(vo.getId());
        // 再传 1 字节 → 超配额
        assertTrue(assertThrows(IllegalArgumentException.class,
                () -> service(o).upload(8L, multipart("b.txt", "x".getBytes(StandardCharsets.UTF_8))))
                .getMessage().contains("配额"));
    }

    // ---------------- 去重 ----------------

    @Test
    void 同一用户重复上传同内容复用不重复计配额() throws Exception {
        byte[] content = pdf("same");
        UserFileService svc = service(null);
        UserFileUploadVO a = svc.upload(1L, multipart("a.pdf", content));
        UserFileUploadVO b = svc.upload(1L, multipart("a.pdf", content));
        assertEquals(Boolean.FALSE, a.getDeduped());
        assertEquals(Boolean.TRUE, b.getDeduped());
        assertEquals(a.getId(), b.getId());
        assertEquals(1, countStoredFiles());
        assertEquals(content.length, mapper.sumSizeByOwner(1L));
    }

    @Test
    void 不同用户同内容各自可见但物理只存一份() throws Exception {
        byte[] content = pdf("shared content");
        UserFileService svc = service(null);
        UserFileUploadVO a = svc.upload(1L, multipart("a.pdf", content));
        UserFileUploadVO b = svc.upload(2L, multipart("a.pdf", content));
        assertNotNull(a.getId());
        assertNotNull(b.getId());
        assertTrue(!a.getId().equals(b.getId()), "不同 owner 应各自一条");
        assertEquals(1, countStoredFiles(), "物理文件应只存一份");
    }

    // ---------------- 重命名 / 删除 / 下载授权 ----------------

    @Test
    void 重命名成功() {
        UserFileUploadVO vo = service(null).upload(1L, multipart("a.pdf", pdf("x")));
        UserFileVO renamed = service(null).rename(1L, vo.getId(), "新名字.pdf");
        assertEquals("新名字.pdf", renamed.getFileName());
    }

    @Test
    void 重命名任意扩展名均可_全类型放开() {
        UserFileUploadVO vo = service(null).upload(1L, multipart("a.pdf", pdf("x")));
        UserFileVO renamed = service(null).rename(1L, vo.getId(), "x.exe.pdf");
        assertEquals("x.exe.pdf", renamed.getFileName());
    }

    @Test
    void 重命名无扩展名自动补原扩展名() {
        UserFileUploadVO vo = service(null).upload(1L, multipart("a.pdf", pdf("x")));
        assertEquals("noext.pdf", service(null).rename(1L, vo.getId(), "noext").getFileName());
    }

    @Test
    void 软删后下载404越权403() {
        UserFileService svc = service(null);
        UserFileUploadVO vo = svc.upload(1L, multipart("a.pdf", pdf("x")));
        // 另一用户下载 → 403
        assertThrows(AccessDeniedException.class, () -> svc.requireDownloadable(vo.getId(), user(2L)));
        // 管理员下载 → 200
        assertNotNull(svc.requireDownloadable(vo.getId(), user(3L, "file.manage")));
        // 软删后本人下载 → 404
        svc.softDelete(1L, vo.getId());
        assertThrows(com.ojtime.web.common.ResourceNotFoundException.class,
                () -> svc.requireDownloadable(vo.getId(), user(1L)));
    }

    private long countStoredFilesQuiet() {
        try {
            return countStoredFiles();
        } catch (IOException e) {
            return -1;
        }
    }
}
