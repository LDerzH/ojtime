package com.ojtime.web.file.service;

import com.ojtime.web.sensitive.SensitiveGuard;
import com.ojtime.web.ratelimit.RateLimitGuard;
import com.ojtime.web.ratelimit.RateScope;
import com.ojtime.web.sensitive.SensitiveOcrService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.ojtime.web.audit.Audit;
import com.ojtime.web.common.ResourceNotFoundException;
import com.ojtime.web.common.TooManyRequestsException;
import com.ojtime.web.file.config.FileSettings;
import com.ojtime.web.file.dto.FileObjectAdminVO;
import com.ojtime.web.file.dto.FileObjectPageVO;
import com.ojtime.web.file.dto.FileUploadVO;
import com.ojtime.web.file.entity.FileObject;
import com.ojtime.web.file.mapper.FileObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.OffsetDateTime;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 文件业务服务（135）：校验 → 重编码 → 去重 → 落库 → VO。
 *
 * <p>校验顺序（任一不过即 400/429，文案明确，见方案 §4.3）：</p>
 * <ol>
 *   <li>上传开关 {@code file.uploadEnabled}</li>
 *   <li>非空 + 大小 ≤ {@code file.maxSizeMb}</li>
 *   <li>磁盘水位 {@code file.minFreeMb}（0 = 不检查）</li>
 *   <li>魔数嗅探（不信任扩展名/Content-Type）+ 扩展名白名单 {@code file.allowedExt}</li>
 *   <li><b>重新编码</b>（{@link ImageCodec}）：去 polyglot、剥 EXIF、防解码炸弹；读不出 → 400</li>
 *   <li>频率限制 {@code file.ratePerMinute}（超 → 429）</li>
 *   <li>hash 去重（命中直接复用，不落盘不新增）</li>
 *   <li>单账号配额 {@code file.quotaPerUserMb}（0 = 不限）</li>
 *   <li>落盘（hash 命名，分片目录）+ 落库</li>
 * </ol>
 *
 * <p><b>落盘字节 = 我方重新编码的产物</b>，与用户上传的原始字节无关。</p>
 */
@Service
public class FileService {

    private static final Logger log = LoggerFactory.getLogger(FileService.class);

    /** 频率窗口（毫秒）。 */
    private static final long RATE_WINDOW_MS = 60_000L;

    /** 默认用途标签。 */
    private static final String SCOPE_DEFAULT = "common";

    private final FileObjectMapper fileMapper;
    private final FileStorageService storage;
    private final FileRefService fileRefService;
    private final FileSettings settings;

    /** 图片审核异步服务（可选注入；未装配时为 null，不影响上传）。 */
    private SensitiveOcrService ocrService;

    /** 每用户近 1 分钟上传时间戳（单实例内存限流；站点规模小，够用）。 */
    private final Map<Long, Deque<Long>> rateBuckets = new ConcurrentHashMap<>();

    public FileService(FileObjectMapper fileMapper, FileStorageService storage,
                       FileRefService fileRefService, FileSettings settings) {
        this.fileMapper = fileMapper;
        this.storage = storage;
        this.fileRefService = fileRefService;
        this.settings = settings;
    }

    /** 图片审核服务通过 setter 注入（保持构造签名不变，便于单测）。 */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setOcrService(SensitiveOcrService ocrService) {
        this.ocrService = ocrService;
    }

    // ------------------------------------------------------------------
    // 上传
    // ------------------------------------------------------------------

    /**
     * 上传（重编码 + 去重）。
     *
     * @param ownerId 上传者（用于配额与限流；可空表示匿名，配额按 null 不计）
     * @param file    multipart 文件
     * @param scope   用途标签（common/avatar/banner…；空则 common）
     */
    @Audit(action = "file.upload", targetType = "file")
    public FileUploadVO upload(Long ownerId, MultipartFile file, String scope) {
        if (!settings.uploadEnabled()) {
            throw new IllegalArgumentException("文件上传功能已关闭");
        }
        // 限流联动：纯频率 + 敏感词冷却（429）
        RateLimitGuard.check(ownerId, RateScope.UPLOAD);
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("请选择要上传的文件");
        }
        long maxBytes = settings.maxSizeBytes();
        if (file.getSize() > maxBytes) {
            throw new IllegalArgumentException("文件超过大小上限（" + settings.maxSizeMb() + "MB）");
        }
        long minFreeMb = settings.minFreeMb();
        if (minFreeMb > 0 && storage.usableSpaceMb() < minFreeMb) {
            throw new IllegalArgumentException("服务器磁盘空间不足，暂时无法上传，请联系管理员");
        }

        byte[] raw;
        try {
            raw = file.getBytes();
        } catch (IOException e) {
            throw new IllegalStateException("读取上传文件失败: " + e.getMessage(), e);
        }
        if (raw.length == 0) {
            throw new IllegalArgumentException("请选择要上传的文件");
        }

        // 敏感词兜一层：原文件名（图片本身不做 OCR）
        String originalName = file.getOriginalFilename();
        if (originalName != null && !originalName.isBlank()) {
            SensitiveGuard.check(ownerId, "file", originalName);
        }

        // 魔数嗅探（不信任扩展名与 Content-Type）
        ImageCodec.Kind kind = ImageCodec.sniff(raw);
        if (kind == null) {
            throw new IllegalArgumentException("不是有效的图片文件（支持 png / jpg / gif / webp，不支持 SVG）");
        }
        if (!settings.allowedExt().contains(kind.ext())) {
            throw new IllegalArgumentException("不支持的图片类型: " + kind.ext());
        }

        // 重新编码（去 polyglot / 剥 EXIF / 防解码炸弹）
        ImageCodec.Decoded decoded = ImageCodec.reencode(raw, kind, settings.maxPixels());
        if (!settings.allowedExt().contains(decoded.ext())) {
            // 重编码后格式（如 webp → png）仍需在白名单内
            throw new IllegalArgumentException("不支持的图片类型: " + decoded.ext());
        }

        String hash = sha256Hex(decoded.bytes());

        // 频率限制（去重之前：每次请求都计数，防刷）
        checkRate(ownerId);

        // hash 去重：命中直接复用（不落盘、不新增）
        FileObject existing = fileMapper.selectByHash(hash);
        if (existing != null) {
            submitOcr(ownerId, hash, decoded.bytes(), decoded.mime());
            return toVO(existing, true);
        }

        // 单账号配额
        long quota = settings.quotaBytes();
        if (quota > 0 && ownerId != null) {
            long used = fileMapper.sumSizeByOwner(ownerId);
            if (used + decoded.bytes().length > quota) {
                throw new IllegalArgumentException(
                        "已超出个人存储配额（" + settings.quotaPerUserMb() + "MB），可联系老师清理");
            }
        }

        String rel = storage.store(decoded.bytes(), hash, decoded.ext());

        FileObject fo = new FileObject();
        fo.setOwnerId(ownerId);
        fo.setHash(hash);
        fo.setMime(decoded.mime());
        fo.setExt(decoded.ext());
        fo.setSizeBytes((long) decoded.bytes().length);
        fo.setWidth(decoded.width());
        fo.setHeight(decoded.height());
        fo.setStoragePath(rel);
        fo.setScope(normalizeScope(scope));
        fo.setRefCount(0);
        fo.setDeleted(false);
        try {
            fileMapper.insert(fo);
        } catch (DuplicateKeyException e) {
            // 并发同图：另一请求已插入 → 复用（落盘同一路径，无副作用）
            FileObject again = fileMapper.selectByHash(hash);
            if (again != null) {
                submitOcr(ownerId, hash, decoded.bytes(), decoded.mime());
                return toVO(again, true);
            }
            throw e;
        }
        // 图片审核：异步投递（先放行后审核，绝不阻塞上传）
        submitOcr(ownerId, hash, decoded.bytes(), decoded.mime());
        return toVO(fo, false);
    }

    // ------------------------------------------------------------------
    // 读取 / 管理
    // ------------------------------------------------------------------

    /**
     * 按 id 取文件元信息。<b>软删的文件仍可取</b>（旧 URL 不裂图，见方案 §9）。
     *
     * @throws ResourceNotFoundException 不存在
     */
    public FileObject requireById(Long id) {
        if (id == null) {
            throw new IllegalArgumentException("id 不能为空");
        }
        FileObject fo = fileMapper.selectById(id);
        if (fo == null) {
            throw new ResourceNotFoundException("文件不存在: id=" + id);
        }
        return fo;
    }

    /** 读取文件字节（供 HTTP 流式返回）。 */
    public byte[] loadBytes(Long id) {
        FileObject fo = requireById(id);
        return storage.load(fo.getStoragePath());
    }

    /**
     * 管理端分页（排除已软删；可按 scope 过滤；可按「是否被引用」过滤）。
     *
     * <p>137：引用次数为<b>实时计算</b>（{@link FileRefService#countIndex()} 一次聚合），
     * 不再依赖 {@code file_object.ref_count} 旧列；{@code unreferenced=true} 时只返回孤儿图。</p>
     *
     * @param unreferenced null=全部；true=仅未被引用；false=仅被引用
     */
    public FileObjectPageVO adminPage(long page, long size, String scope, Boolean unreferenced) {
        long p = Math.max(1, page);
        long s = Math.min(Math.max(1, size <= 0 ? 20 : size), 100);

        Map<Long, Integer> refIndex = fileRefService.countIndex();
        Set<Long> referenced = refIndex.keySet();

        LambdaQueryWrapper<FileObject> q = new LambdaQueryWrapper<FileObject>()
                .eq(FileObject::getDeleted, false)
                .eq(scope != null && !scope.isBlank(), FileObject::getScope, scope)
                .orderByDesc(FileObject::getId);
        if (Boolean.TRUE.equals(unreferenced) && !referenced.isEmpty()) {
            q.notIn(FileObject::getId, referenced);
        } else if (Boolean.FALSE.equals(unreferenced) && !referenced.isEmpty()) {
            q.in(FileObject::getId, referenced);
        } else if (Boolean.FALSE.equals(unreferenced)) {
            // 要求「仅被引用」但全站无任何引用 → 空结果
            q.eq(FileObject::getId, -1L);
        }
        Page<FileObject> result = fileMapper.selectPage(new Page<>(p, s), q);
        FileObjectPageVO vo = new FileObjectPageVO();
        vo.setTotal(result.getTotal());
        vo.setPage(p);
        vo.setSize(s);
        for (FileObject fo : result.getRecords()) {
            FileObjectAdminVO item = toAdminVO(fo);
            item.setRefCount(refIndex.getOrDefault(fo.getId(), 0));
            vo.getItems().add(item);
        }
        return vo;
    }

    /**
     * 管理端软删（{@code deleted=true}）：从列表/去重中移除，但物理文件与旧 URL 保留
     * （防线上内容裂图）。重复删除幂等。
     */
    @Audit(action = "file.delete", targetType = "file", idArg = 0)
    public void softDelete(Long id) {
        FileObject fo = requireById(id);
        if (Boolean.TRUE.equals(fo.getDeleted())) {
            return;
        }
        fo.setDeleted(true);
        fileMapper.updateById(fo);
    }

    // ------------------------------------------------------------------
    // 内部
    // ------------------------------------------------------------------

    /** 频率限制：近 1 分钟内请求数超过阈值 → 429（0 = 不限）。 */
    private void checkRate(Long ownerId) {
        int max = settings.ratePerMinute();
        if (max <= 0 || ownerId == null) {
            return;
        }
        long now = System.currentTimeMillis();
        Deque<Long> q = rateBuckets.computeIfAbsent(ownerId, k -> new ArrayDeque<>());
        synchronized (q) {
            while (!q.isEmpty() && now - q.peekFirst() >= RATE_WINDOW_MS) {
                q.pollFirst();
            }
            if (q.size() >= max) {
                throw new TooManyRequestsException("上传过于频繁，请稍后再试");
            }
            q.addLast(now);
        }
    }

    /** 异步投递图片审核（幂等：同一 hash 已扫描过则由 OCR 服务内部跳过）。任何异常都忽略。 */
    private void submitOcr(Long ownerId, String hash, byte[] bytes, String mime) {
        SensitiveOcrService svc = this.ocrService;
        if (svc == null) {
            return;
        }
        try {
            svc.submitImage(ownerId, "file", hash, bytes, mime);
        } catch (Exception e) {
            log.debug("图片审核投递异常（忽略，不影响上传）: {}", e.toString());
        }
    }

    private static String normalizeScope(String scope) {
        if (scope == null || scope.isBlank()) {
            return SCOPE_DEFAULT;
        }
        String s = scope.trim().toLowerCase(java.util.Locale.ROOT);
        // 只允许字母数字下划线连字符，长度 ≤ 32（防脏数据）
        if (!s.matches("[a-z0-9_-]{1,32}")) {
            return SCOPE_DEFAULT;
        }
        return s;
    }

    private static FileUploadVO toVO(FileObject fo, boolean deduped) {
        FileUploadVO vo = new FileUploadVO();
        vo.setId(fo.getId());
        vo.setUrl("/api/files/" + fo.getId());
        vo.setMime(fo.getMime());
        vo.setSize(fo.getSizeBytes());
        vo.setWidth(fo.getWidth());
        vo.setHeight(fo.getHeight());
        vo.setDeduped(deduped);
        return vo;
    }

    private static FileObjectAdminVO toAdminVO(FileObject fo) {
        FileObjectAdminVO vo = new FileObjectAdminVO();
        vo.setId(fo.getId());
        vo.setOwnerId(fo.getOwnerId());
        vo.setHash(fo.getHash());
        vo.setMime(fo.getMime());
        vo.setExt(fo.getExt());
        vo.setSizeBytes(fo.getSizeBytes());
        vo.setWidth(fo.getWidth());
        vo.setHeight(fo.getHeight());
        vo.setScope(fo.getScope());
        vo.setRefCount(fo.getRefCount());
        vo.setDeleted(fo.getDeleted());
        vo.setCreatedAt(fo.getCreatedAt() == null ? OffsetDateTime.now() : fo.getCreatedAt());
        vo.setUrl("/api/files/" + fo.getId());
        return vo;
    }

    /** sha256 十六进制小写。 */
    static String sha256Hex(byte[] data) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] d = md.digest(data);
            StringBuilder sb = new StringBuilder(d.length * 2);
            for (byte b : d) {
                sb.append(Character.forDigit((b >> 4) & 0xF, 16));
                sb.append(Character.forDigit(b & 0xF, 16));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 不可用", e);
        }
    }
}
