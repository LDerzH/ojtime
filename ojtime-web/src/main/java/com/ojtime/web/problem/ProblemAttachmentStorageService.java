package com.ojtime.web.problem;

import com.ojtime.web.common.ResourceNotFoundException;
import com.ojtime.web.config.StorageProperties;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileStore;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * 题目附件存储层（<b>纯存储</b>）：原样落盘 / 读取 / 删除 / 空间。
 *
 * <p>与 135 图床的区别：<b>不重编码</b>，字节原样写入（zip / pdf / doc / 图片 等任意类型零改动）。</p>
 *
 * <p>落盘布局：{@code <storage.root>/attachments/<hash前2>/<hash3-4>/<hash>.<ext>}。
 * 落盘名<b>完全不使用用户文件名</b>（免疫路径穿越 / 双扩展名 / 空字节）；
 * 同内容（同 hash）只落盘一份（幂等：已存在则不重写）。</p>
 *
 * <p>安全断言：所有路径经 {@code normalize()} 且必须落在 {@code attachments/} 根内；
 * 存储根位于 Webroot 之外，读取一律经后端接口。</p>
 */
@Service
public class ProblemAttachmentStorageService {

    /** 附件子目录（相对 storage.root；与 upload/、myfiles/ 分开，互不干扰）。 */
    private static final String BASE_DIR = "attachments";

    private final StorageProperties storage;

    public ProblemAttachmentStorageService(StorageProperties storage) {
        this.storage = storage;
    }

    /** 存储根（绝对、规范化）。 */
    public Path rootDir() {
        return storage.rootPath().toAbsolutePath().normalize();
    }

    /** 附件根（绝对、规范化）。 */
    public Path baseDir() {
        return rootDir().resolve(BASE_DIR).normalize();
    }

    /** 计算相对 storage.root 的落盘路径（不落盘），形如 {@code attachments/ab/cd/<hash>.pdf}。 */
    public String relativePath(String hash, String ext) {
        String h = requireHash(hash);
        String e = sanitizeExt(ext);
        return BASE_DIR + "/" + h.substring(0, 2) + "/" + h.substring(2, 4) + "/" + h + "." + e;
    }

    /**
     * 原样落盘（幂等：同路径已存在则不重写——同 hash 内容必然相同）。
     *
     * @return 相对 storage.root 的路径（写库用）
     */
    public String store(byte[] data, String hash, String ext) {
        if (data == null || data.length == 0) {
            throw new IllegalArgumentException("空文件");
        }
        String rel = relativePath(hash, ext);
        Path target = safeResolve(rel);
        try {
            Files.createDirectories(target.getParent());
            if (!Files.exists(target)) {
                Path tmp = Files.createTempFile(target.getParent(), ".ojf", ".tmp");
                try {
                    Files.write(tmp, data);
                    try {
                        Files.move(tmp, target,
                                StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                    } catch (AtomicMoveNotSupportedException ex) {
                        Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
                    }
                } finally {
                    Files.deleteIfExists(tmp);
                }
            }
        } catch (IOException e) {
            throw new IllegalStateException("写入附件失败: " + e.getMessage(), e);
        }
        return rel;
    }

    /** 读取文件字节。文件不存在 → 404。 */
    public byte[] load(String rel) {
        Path p = safeResolve(rel);
        if (!Files.isRegularFile(p)) {
            throw new ResourceNotFoundException("附件不存在或已被清理");
        }
        try {
            return Files.readAllBytes(p);
        } catch (IOException e) {
            throw new IllegalStateException("读取附件失败: " + e.getMessage(), e);
        }
    }

    /** 物理删除（best-effort，失败静默）。 */
    public void delete(String rel) {
        try {
            Files.deleteIfExists(safeResolve(rel));
        } catch (IOException ignored) {
            // 清理失败不掩盖主错误
        }
    }

    /** 附件目录可用空间（MB）。 */
    public long usableSpaceMb() {
        try {
            Path p = baseDir();
            if (!Files.exists(p)) {
                Files.createDirectories(p);
            }
            FileStore fs = Files.getFileStore(p);
            return fs.getUsableSpace() / (1024L * 1024L);
        } catch (IOException e) {
            return Long.MAX_VALUE;
        }
    }

    // ------------------------------------------------------------------
    // 内部
    // ------------------------------------------------------------------

    /** 解析相对路径为绝对路径，并断言落在 attachments/ 根内（防越界）。 */
    private Path safeResolve(String rel) {
        if (rel == null || rel.isBlank()) {
            throw new IllegalArgumentException("非法文件路径");
        }
        Path p = rootDir().resolve(rel).normalize();
        if (!p.startsWith(baseDir())) {
            throw new IllegalStateException("非法文件路径（越界）: " + rel);
        }
        return p;
    }

    private static String requireHash(String hash) {
        if (hash == null || !hash.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException("非法文件哈希");
        }
        return hash;
    }

    private static String sanitizeExt(String ext) {
        if (ext == null) {
            throw new IllegalArgumentException("非法文件扩展名");
        }
        String e = ext.trim().toLowerCase(java.util.Locale.ROOT);
        if (!e.matches("[a-z0-9]{1,16}")) {
            throw new IllegalArgumentException("非法文件扩展名");
        }
        return e;
    }
}
