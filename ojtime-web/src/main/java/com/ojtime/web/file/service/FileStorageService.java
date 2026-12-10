package com.ojtime.web.file.service;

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
 * 文件「存储」（135，<b>纯存储层</b>）：分片落盘 / 读取 / 删除，不含任何业务校验。
 *
 * <p>落盘布局：{@code <storage.root>/upload/<hash前2>/<hash3-4>/<hash>.<ext>}，
 * 避免单目录堆几万文件。落盘名<b>完全不使用用户文件名</b>（免疫路径穿越 / 双扩展名 / 空字节）。</p>
 *
 * <p>安全断言：所有路径都经 {@code normalize()} 且必须落在 {@code upload/} 根内
 * （{@link #safeResolve}），越界即抛错（正常流程不会触发，纯防御）。</p>
 *
 * <p>存储根在 {@code ojtime.storage.root}，<b>位于 Webroot 之外</b>；
 * 读取一律经后端接口，绝不暴露物理路径、不做目录直读。</p>
 */
@Service
public class FileStorageService {

    /** 上传子目录（相对 storage.root）。 */
    private static final String UPLOAD_DIR = "upload";

    private final StorageProperties storage;

    public FileStorageService(StorageProperties storage) {
        this.storage = storage;
    }

    /** 存储根（绝对、规范化）。 */
    public Path rootDir() {
        return storage.rootPath().toAbsolutePath().normalize();
    }

    /** 上传根（绝对、规范化）。 */
    public Path uploadRoot() {
        return rootDir().resolve(UPLOAD_DIR).normalize();
    }

    /**
     * 计算相对 storage.root 的落盘路径（不落盘）。
     *
     * @param hash 64 位十六进制 sha256
     * @param ext  扩展名（png/jpg/gif）
     * @return 形如 {@code upload/ab/cd/<hash>.png}
     */
    public String relativePath(String hash, String ext) {
        String h = requireHash(hash);
        String e = sanitizeExt(ext);
        return UPLOAD_DIR + "/" + h.substring(0, 2) + "/" + h.substring(2, 4) + "/" + h + "." + e;
    }

    /**
     * 落盘（幂等：已存在同路径文件则不重写，内容必然相同——同 hash）。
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
            throw new IllegalStateException("写入文件失败: " + e.getMessage(), e);
        }
        return rel;
    }

    /**
     * 读取文件字节。
     *
     * @throws ResourceNotFoundException 文件不存在
     */
    public byte[] load(String rel) {
        Path p = safeResolve(rel);
        if (!Files.isRegularFile(p)) {
            throw new ResourceNotFoundException("文件不存在或已被清理");
        }
        try {
            return Files.readAllBytes(p);
        } catch (IOException e) {
            throw new IllegalStateException("读取文件失败: " + e.getMessage(), e);
        }
    }

    /** 物理删除（best-effort，失败静默）。<b>业务删除走软删，本方法仅内部/清理用。</b> */
    public void delete(String rel) {
        try {
            Files.deleteIfExists(safeResolve(rel));
        } catch (IOException ignored) {
            // 清理失败不掩盖主错误
        }
    }

    /** 上传目录可用空间（MB）；目录不存在时按根盘统计。 */
    public long usableSpaceMb() {
        try {
            Path p = uploadRoot();
            if (!Files.exists(p)) {
                Files.createDirectories(p);
            }
            FileStore fs = Files.getFileStore(p);
            return fs.getUsableSpace() / (1024L * 1024L);
        } catch (IOException e) {
            return Long.MAX_VALUE; // 查不到时不阻塞上传
        }
    }

    // ------------------------------------------------------------------
    // 内部
    // ------------------------------------------------------------------

    /** 解析相对路径为绝对路径，并断言落在 upload/ 根内（防越界）。 */
    private Path safeResolve(String rel) {
        if (rel == null || rel.isBlank()) {
            throw new IllegalArgumentException("非法文件路径");
        }
        Path p = rootDir().resolve(rel).normalize();
        if (!p.startsWith(uploadRoot())) {
            throw new IllegalStateException("非法文件路径（越界）: " + rel);
        }
        return p;
    }

    /** 校验 hash：64 位十六进制小写（去重键，也是落盘名）。 */
    private static String requireHash(String hash) {
        if (hash == null || !hash.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException("非法文件哈希");
        }
        return hash;
    }

    /** 清洗扩展名：仅允许 [a-z0-9]，长度 1..16。 */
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
