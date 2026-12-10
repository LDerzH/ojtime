package com.ojtime.web.file;

import com.ojtime.web.common.ResourceNotFoundException;
import com.ojtime.web.common.TooManyRequestsException;
import com.ojtime.web.config.StorageProperties;
import com.ojtime.web.file.config.FileSettings;
import com.ojtime.web.file.dto.FileUploadVO;
import com.ojtime.web.file.entity.FileObject;
import com.ojtime.web.file.mapper.FileObjectMapper;
import com.ojtime.web.file.service.FileRefService;
import com.ojtime.web.file.service.FileService;
import com.ojtime.web.file.service.FileStorageService;
import com.ojtime.web.setting.SystemSettingService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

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
 * {@link FileService} 业务单测（135）：大小 / 配额 / 白名单 / 魔数 / 去重 / 限流 / 开关，
 * 以及 polyglot / EXIF / 解码炸弹的「落盘字节」级验证。
 *
 * <p>用内存假 mapper + 真实 {@link FileStorageService}（{@link TempDir}）驱动，不依赖数据库。</p>
 */
class FileServiceTest {

    @TempDir
    Path tmp;

    /** 内存假库（替代 FileObjectMapper）。 */
    private final Map<String, FileObject> byHash = new LinkedHashMap<>();
    private final Map<Long, FileObject> byId = new LinkedHashMap<>();
    private long seq = 1;

    private FileObjectMapper mapper;
    private FileStorageService storage;

    static byte[] fixture(String name) throws Exception {
        try (InputStream in = FileServiceTest.class.getResourceAsStream("/file-fixtures/" + name)) {
            assertNotNull(in, "缺少夹具: " + name);
            return in.readAllBytes();
        }
    }

    @BeforeEach
    void setUp() {
        byHash.clear();
        byId.clear();
        seq = 1;
        mapper = mock(FileObjectMapper.class);
        when(mapper.selectByHash(anyString())).thenAnswer(inv -> byHash.get(inv.getArgument(0, String.class)));
        when(mapper.selectById(any())).thenAnswer(inv -> byId.get(toLong(inv.getArgument(0))));
        when(mapper.sumSizeByOwner(anyLong())).thenAnswer(inv -> {
            long owner = inv.getArgument(0, Long.class);
            return byId.values().stream()
                    .filter(f -> !Boolean.TRUE.equals(f.getDeleted()))
                    .filter(f -> f.getOwnerId() != null && f.getOwnerId() == owner)
                    .mapToLong(f -> f.getSizeBytes() == null ? 0 : f.getSizeBytes())
                    .sum();
        });
        when(mapper.insert(any(FileObject.class))).thenAnswer(inv -> {
            FileObject f = inv.getArgument(0, FileObject.class);
            f.setId(seq++);
            if (f.getCreatedAt() == null) {
                f.setCreatedAt(OffsetDateTime.now());
            }
            byHash.put(f.getHash(), f);
            byId.put(f.getId(), f);
            return 1;
        });
        when(mapper.updateById(any(FileObject.class))).thenAnswer(inv -> {
            FileObject f = inv.getArgument(0, FileObject.class);
            byId.put(f.getId(), f);
            byHash.put(f.getHash(), f);
            return 1;
        });

        StorageProperties sp = new StorageProperties();
        sp.setRoot(tmp.toString());
        storage = new FileStorageService(sp);
    }

    private static Long toLong(Object o) {
        return o == null ? null : ((Number) o).longValue();
    }

    private FileService service(Map<String, String> overrides) {
        // 137：FileService 新增 FileRefService 依赖（引用计数）；单测不涉及反查 → 用空索引的假实现
        FileRefService refService = mock(FileRefService.class);
        when(refService.countIndex()).thenReturn(new java.util.HashMap<>());
        return new FileService(mapper, storage, refService, settings(overrides));
    }

    /** 构造 FileSettings：默认值 + 覆盖（minFreeMb 默认 0，避免磁盘水位干扰单测）。 */
    private static FileSettings settings(Map<String, String> overrides) {
        Map<String, String> vals = new HashMap<>();
        vals.put("file.uploadEnabled", "true");
        vals.put("file.maxSizeMb", "5");
        vals.put("file.allowedExt", "png,jpg,jpeg,gif,webp");
        vals.put("file.ratePerMinute", "20");
        vals.put("file.quotaPerUserMb", "200");
        vals.put("file.publicRead", "true");
        vals.put("file.minFreeMb", "0");
        vals.put("file.maxPixels", "40000000");
        if (overrides != null) {
            vals.putAll(overrides);
        }
        SystemSettingService svc = mock(SystemSettingService.class);
        when(svc.getRaw(anyString())).thenAnswer(inv -> vals.getOrDefault(inv.getArgument(0, String.class), ""));
        return new FileSettings(svc);
    }

    private static MultipartFile multipart(String name, byte[] content) {
        return new MockMultipartFile("file", name, "application/octet-stream", content);
    }

    private long countStoredFiles() throws IOException {
        Path root = tmp.resolve("upload");
        if (!Files.exists(root)) {
            return 0;
        }
        try (Stream<Path> s = Files.walk(root)) {
            return s.filter(Files::isRegularFile).count();
        }
    }

    private static boolean containsAscii(byte[] haystack, String needle) {
        byte[] n = needle.getBytes(StandardCharsets.ISO_8859_1);
        outer:
        for (int i = 0; i + n.length <= haystack.length; i++) {
            for (int j = 0; j < n.length; j++) {
                if (haystack[i + j] != n[j]) {
                    continue outer;
                }
            }
            return true;
        }
        return false;
    }

    // ---------------- 正常上传 ----------------

    @Test
    void 上传PNG成功且宽高正确() throws Exception {
        FileUploadVO vo = service(null).upload(1L, multipart("a.png", fixture("png-4x3.png")), "common");
        assertNotNull(vo.getId());
        assertEquals("/api/files/" + vo.getId(), vo.getUrl());
        assertEquals("image/png", vo.getMime());
        assertEquals(4, vo.getWidth());
        assertEquals(3, vo.getHeight());
        assertEquals(Boolean.FALSE, vo.getDeduped());
        assertEquals(1, countStoredFiles());
    }

    @Test
    void 上传JPG与GIF成功() throws Exception {
        FileUploadVO jpg = service(null).upload(1L, multipart("a.jpg", fixture("jpg-5x2.jpg")), null);
        assertEquals("image/jpeg", jpg.getMime());
        assertEquals(5, jpg.getWidth());
        FileUploadVO gif = service(null).upload(1L, multipart("a.gif", fixture("gif-3x3.gif")), null);
        assertEquals("image/gif", gif.getMime());
        assertEquals(3, gif.getHeight());
    }

    @Test
    void 上传WEBP转为PNG落盘() throws Exception {
        FileUploadVO vo = service(null).upload(1L, multipart("a.webp", fixture("webp-6x4.webp")), null);
        assertEquals("image/png", vo.getMime(), "WebP 无写入器，落盘应为 PNG");
        assertEquals(6, vo.getWidth());
        assertEquals(4, vo.getHeight());
        FileObject f = byId.get(vo.getId());
        assertEquals("png", f.getExt());
    }

    // ---------------- 拒绝类 ----------------

    @Test
    void 超过大小上限返回400() {
        Map<String, String> o = new HashMap<>();
        o.put("file.maxSizeMb", "1");
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> service(o).upload(1L, multipart("big.png", new byte[2 * 1024 * 1024]), null));
        assertTrue(ex.getMessage().contains("上限"), ex.getMessage());
    }

    @Test
    void 超过配额返回400() throws Exception {
        // 预置：该用户已用满 1MB 配额（quota = 1MB）
        FileObject used = new FileObject();
        used.setId(seq++);
        used.setOwnerId(7L);
        used.setHash("0".repeat(64));
        used.setSizeBytes(1024L * 1024L);
        used.setDeleted(false);
        used.setCreatedAt(OffsetDateTime.now());
        byId.put(used.getId(), used);
        byHash.put(used.getHash(), used);

        Map<String, String> o = new HashMap<>();
        o.put("file.quotaPerUserMb", "1");
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> service(o).upload(7L, multipart("a.png", fixture("png-4x3.png")), null));
        assertTrue(ex.getMessage().contains("配额"), ex.getMessage());
    }

    @Test
    void 白名单外的GIF被拒() throws Exception {
        Map<String, String> o = new HashMap<>();
        o.put("file.allowedExt", "png,jpg");
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> service(o).upload(1L, multipart("a.gif", fixture("gif-3x3.gif")), null));
        assertTrue(ex.getMessage().contains("不支持"), ex.getMessage());
    }

    @Test
    void 扩展名伪装zip改名png被拒() throws Exception {
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> service(null).upload(1L, multipart("evil.png", fixture("fake.png")), null));
        assertTrue(ex.getMessage().contains("不是有效的图片"), ex.getMessage());
        assertEquals(0, countStoredFiles());
    }

    @Test
    void SVG被拒() throws Exception {
        assertThrows(IllegalArgumentException.class,
                () -> service(null).upload(1L, multipart("x.svg", fixture("evil.svg")), null));
    }

    @Test
    void 解码炸弹被拒() throws Exception {
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> service(null).upload(1L, multipart("bomb.png", fixture("bomb-30000x30000.png")), null));
        assertTrue(ex.getMessage().contains("像素过大"), ex.getMessage());
        assertEquals(0, countStoredFiles());
    }

    @Test
    void 上传开关关闭返回400() throws Exception {
        Map<String, String> o = new HashMap<>();
        o.put("file.uploadEnabled", "false");
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> service(o).upload(1L, multipart("a.png", fixture("png-4x3.png")), null));
        assertTrue(ex.getMessage().contains("关闭"), ex.getMessage());
    }

    @Test
    void 空文件返回400() {
        assertThrows(IllegalArgumentException.class,
                () -> service(null).upload(1L, multipart("a.png", new byte[0]), null));
    }

    // ---------------- polyglot / EXIF 落盘字节验证 ----------------

    @Test
    void polyglot落盘字节不含PHP() throws Exception {
        byte[] raw = fixture("polyglot.jpg");
        FileUploadVO vo = service(null).upload(1L, multipart("a.jpg", raw), null);
        FileObject f = byId.get(vo.getId());
        byte[] onDisk = storage.load(f.getStoragePath());
        assertTrue(!containsAscii(onDisk, "<?php"), "落盘字节不应含 <?php");
        assertTrue(!containsAscii(onDisk, "system("), "落盘字节不应含可执行代码");
        assertEquals(5, vo.getWidth());
        assertEquals(2, vo.getHeight());
    }

    @Test
    void EXIF落盘被剥离() throws Exception {
        FileUploadVO vo = service(null).upload(1L, multipart("a.jpg", fixture("exif-gps.jpg")), null);
        FileObject f = byId.get(vo.getId());
        byte[] onDisk = storage.load(f.getStoragePath());
        assertTrue(!containsAscii(onDisk, "GPSMARKER135"), "落盘字节不应含 EXIF/GPS 标记");
    }

    // ---------------- 去重 / 限流 ----------------

    @Test
    void hash去重同图两次同一id且落盘一份() throws Exception {
        FileService svc = service(null);
        byte[] png = fixture("png-4x3.png");
        FileUploadVO first = svc.upload(1L, multipart("a.png", png), null);
        FileUploadVO second = svc.upload(1L, multipart("b.png", png), null);
        assertEquals(first.getId(), second.getId());
        assertEquals(Boolean.TRUE, second.getDeduped());
        assertEquals(1, byId.size());
        assertEquals(1, countStoredFiles(), "同图只应落盘一份");
    }

    @Test
    void 频率限制第21次返回429() throws Exception {
        FileService svc = service(null);
        byte[] png = fixture("png-4x3.png");
        for (int i = 1; i <= 20; i++) {
            svc.upload(1L, multipart("a.png", png), null);
        }
        assertThrows(TooManyRequestsException.class,
                () -> svc.upload(1L, multipart("a.png", png), null));
    }

    @Test
    void 忽略不同用户互不影响限流() throws Exception {
        FileService svc = service(null);
        byte[] png = fixture("png-4x3.png");
        for (int i = 1; i <= 20; i++) {
            svc.upload(1L, multipart("a.png", png), null);
        }
        // 另一用户不受影响
        assertNotNull(svc.upload(2L, multipart("a.png", png), null).getId());
    }

    // ---------------- 读取 / 软删 ----------------

    @Test
    void 读取与软删之后仍可读() throws Exception {
        FileService svc = service(null);
        FileUploadVO vo = svc.upload(1L, multipart("a.png", fixture("png-4x3.png")), null);
        assertTrue(svc.loadBytes(vo.getId()).length > 0);
        svc.softDelete(vo.getId());
        assertTrue(svc.requireById(vo.getId()).getDeleted());
        assertTrue(svc.loadBytes(vo.getId()).length > 0, "软删后旧 URL 仍可访问");
    }

    @Test
    void 不存在的id返回404() {
        assertThrows(ResourceNotFoundException.class, () -> service(null).loadBytes(999999L));
    }
}
