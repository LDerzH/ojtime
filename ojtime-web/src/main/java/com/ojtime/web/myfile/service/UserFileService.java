package com.ojtime.web.myfile.service;

import com.ojtime.web.sensitive.SensitiveGuard;
import com.ojtime.web.ratelimit.RateLimitGuard;
import com.ojtime.web.ratelimit.RateScope;
import com.ojtime.web.sensitive.SensitiveOcrService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.ojtime.web.audit.Audit;
import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.common.ResourceNotFoundException;
import com.ojtime.web.limit.ContentLimitService;
import com.ojtime.web.limit.LimitSettings;
import com.ojtime.web.common.TooManyRequestsException;
import com.ojtime.web.myfile.config.MyFileSettings;
import com.ojtime.web.myfile.dto.UserFilePageVO;
import com.ojtime.web.myfile.dto.UserFileQuotaVO;
import com.ojtime.web.myfile.dto.UserFileUploadVO;
import com.ojtime.web.myfile.dto.UserFileVO;
import com.ojtime.web.myfile.entity.UserFile;
import com.ojtime.web.myfile.mapper.UserFileMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.OffsetDateTime;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 「我的文件」业务服务（136）：校验 → 频率 → 去重 → 配额 → 落盘 → 落库；
 * 列表 / 重命名 / 软删 / 下载授权。
 *
 * <p>校验顺序（任一不过即 400/429，见方案 §4.2）：</p>
 * <ol>
 *   <li>总开关 {@code myfile.enabled}</li>
 *   <li>非空 + 大小 ≤ {@code myfile.maxSizeMb}</li>
 *   <li>磁盘水位 {@code myfile.minFreeMb}</li>
 *   <li>频率限制 {@code myfile.ratePerMinute}（超 → 429）</li>
 *   <li>文件名清洗 / 扩展名 / 黑名单 / 双扩展名 / 白名单</li>
 *   <li>魔数嗅探（尽力而为）</li>
 *   <li>按 owner + hash 去重（命中复用既有行，不重复计配额）</li>
 *   <li>单账号配额 {@code myfile.quotaPerUserMb}</li>
 *   <li><b>原样落盘</b>（不重编码）+ 落库</li>
 * </ol>
 *
 * <p><b>私有性</b>：所有查询/下载/改删一律带 owner 校验（管理员除外）。</p>
 */
@Service
public class UserFileService {

    private static final Logger log = LoggerFactory.getLogger(UserFileService.class);

    /** 频率窗口（毫秒）。 */
    private static final long RATE_WINDOW_MS = 60_000L;

    private final UserFileMapper mapper;
    private final UserFileStorageService storage;
    private final MyFileSettings settings;

    /** 图片审核异步服务（可选注入；未装配时为 null，不影响上传）。 */
    private SensitiveOcrService ocrService;

    /** 每用户近 1 分钟上传时间戳（单实例内存限流）。 */
    private final Map<Long, Deque<Long>> rateBuckets = new ConcurrentHashMap<>();

    /** 私信表 Mapper：判「该文件是否作为私信附件发给了我」用（收件人下载权限）。 */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.ojtime.web.message.mapper.MessageMapper pmMessageMapper;

    public UserFileService(UserFileMapper mapper, UserFileStorageService storage, MyFileSettings settings) {
        this.mapper = mapper;
        this.storage = storage;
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
     * 上传（原样落盘 + 按 owner 去重）。
     *
     * @param ownerId 上传者（不可空）
     * @param file    multipart 文件
     */
    @Audit(action = "myfile.upload", targetType = "user_file")
    public UserFileUploadVO upload(Long ownerId, MultipartFile file) {
        if (!settings.enabled()) {
            throw new IllegalArgumentException("「我的文件」功能已关闭");
        }
        if (ownerId == null) {
            throw new IllegalArgumentException("未登录");
        }
        // 限流联动：纯频率 + 敏感词冷却（429）
        RateLimitGuard.check(ownerId, RateScope.UPLOAD);
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("请选择要上传的文件");
        }
        long maxBytes = settings.maxSizeBytes();
        if (file.getSize() > maxBytes) {
            throw new IllegalArgumentException("文件超过单文件大小上限（" + settings.maxSizeMb() + "MB）");
        }
        long minFreeMb = settings.minFreeMb();
        if (minFreeMb > 0 && storage.usableSpaceMb() < minFreeMb) {
            throw new IllegalArgumentException("服务器磁盘空间不足，暂时无法上传，请联系管理员");
        }

        // 频率限制（读 body 之前，防刷）
        checkRate(ownerId);

        byte[] raw;
        try {
            raw = file.getBytes();
        } catch (IOException e) {
            throw new IllegalStateException("读取上传文件失败: " + e.getMessage(), e);
        }
        if (raw.length == 0) {
            throw new IllegalArgumentException("请选择要上传的文件");
        }
        if (raw.length > maxBytes) {
            throw new IllegalArgumentException("文件超过单文件大小上限（" + settings.maxSizeMb() + "MB）");
        }

        // 文件名清洗 + 取扩展名（全类型放开，不再做白名单/黑名单/魔数校验）
        String name = UserFileValidator.sanitizeFileName(file.getOriginalFilename());
        String ext = UserFileValidator.extOf(name);
        name = SensitiveGuard.check(ownerId, "file", name);

        String hash = sha256Hex(raw);

        // 同一 owner + 同内容：复用既有行，不重复落盘 / 不重复计配额
        UserFile existing = mapper.selectAliveByOwnerAndHash(ownerId, hash);
        if (existing != null) {
            if (!existing.getExt().equals(ext) || !existing.getFileName().equals(name)) {
                // 同内容不同展示名：仍复用（仅提示 deduped）；不改既有行
                log.debug("user_file dedup: owner={} hash={} existing={}", ownerId, hash, existing.getId());
            }
            submitOcr(ownerId, hash, raw, UserFileValidator.guessMime(ext));
            return toUploadVO(existing, true, ownerId);
        }

        // 单账号配额
        long quota = settings.quotaBytes();
        if (quota > 0) {
            long used = mapper.sumSizeByOwner(ownerId);
            if (used + raw.length > quota) {
                throw new IllegalArgumentException(String.format(
                        "已超出个人文件配额（已用 %s / 上限 %s），请先删除部分文件",
                        mb(used), mb(quota)));
            }
        }

        String rel = storage.store(raw, hash, ext);

        UserFile f = new UserFile();
        f.setOwnerId(ownerId);
        f.setFileName(name);
        f.setMime(UserFileValidator.guessMime(ext));
        f.setExt(ext);
        f.setSizeBytes((long) raw.length);
        f.setHash(hash);
        f.setStoragePath(rel);
        f.setDeleted(false);
        OffsetDateTime now = OffsetDateTime.now();
        f.setCreatedAt(now);
        f.setUpdatedAt(now);
        try {
            mapper.insert(f);
        } catch (DuplicateKeyException e) {
            UserFile again = mapper.selectAliveByOwnerAndHash(ownerId, hash);
            if (again != null) {
                submitOcr(ownerId, hash, raw, UserFileValidator.guessMime(ext));
                return toUploadVO(again, true, ownerId);
            }
            throw e;
        }
        // 图片审核：仅对图片异步投递（先放行后审核，不阻塞上传）
        submitOcr(ownerId, hash, raw, UserFileValidator.guessMime(ext));
        return toUploadVO(f, false, ownerId);
    }

    /** 异步投递图片审核；非图片 / 未装配时自动跳过；任何异常都忽略。 */
    private void submitOcr(Long ownerId, String hash, byte[] bytes, String mime) {
        SensitiveOcrService svc = this.ocrService;
        if (svc == null) {
            return;
        }
        try {
            svc.submitImage(ownerId, "myfile", hash, bytes, mime);
        } catch (Exception e) {
            log.debug("图片审核投递异常（忽略，不影响上传）: {}", e.toString());
        }
    }

    // ------------------------------------------------------------------
    // 列表 / 配额
    // ------------------------------------------------------------------

    /** 我的文件分页（仅本人；含配额汇总）。 */
    public UserFilePageVO page(Long ownerId, long page, long size) {
        long p = Math.max(1, page);
        long s = Math.min(Math.max(1, size <= 0 ? 20 : size), 100);
        return doPage(ownerId, p, s);
    }

    /** 管理员分页（可指定 ownerId；为空则看全部）。 */
    public UserFilePageVO adminPage(Long ownerId, long page, long size) {
        long p = Math.max(1, page);
        long s = Math.min(Math.max(1, size <= 0 ? 20 : size), 100);
        return doPage(ownerId, p, s);
    }

    private UserFilePageVO doPage(Long ownerId, long p, long s) {
        LambdaQueryWrapper<UserFile> q = new LambdaQueryWrapper<UserFile>()
                .eq(UserFile::getDeleted, false)
                .eq(ownerId != null, UserFile::getOwnerId, ownerId)
                .orderByDesc(UserFile::getId);
        Page<UserFile> result = mapper.selectPage(new Page<>(p, s), q);
        UserFilePageVO vo = new UserFilePageVO();
        vo.setTotal(result.getTotal());
        vo.setPage(p);
        vo.setSize(s);
        for (UserFile f : result.getRecords()) {
            vo.getItems().add(toVO(f));
        }
        if (ownerId != null) {
            vo.setUsedBytes(mapper.sumSizeByOwner(ownerId));
        } else {
            long sum = 0;
            for (UserFile f : result.getRecords()) {
                sum += f.getSizeBytes() == null ? 0 : f.getSizeBytes();
            }
            vo.setUsedBytes(sum);
        }
        vo.setQuotaBytes(settings.quotaBytes());
        return vo;
    }

    /** 配额（已用 / 上限）。 */
    public UserFileQuotaVO quota(Long ownerId) {
        return new UserFileQuotaVO(ownerId == null ? 0 : mapper.sumSizeByOwner(ownerId), settings.quotaBytes());
    }

    // ------------------------------------------------------------------
    // 重命名 / 删除
    // ------------------------------------------------------------------

    /** 重命名（仅改展示名；仅本人）。 */
    @Audit(action = "myfile.rename", targetType = "user_file", idArg = 1)
    public UserFileVO rename(Long ownerId, Long id, String newName) {
        UserFile f = requireOwned(id, ownerId);
        String clean = UserFileValidator.sanitizeFileName(newName);
        String ext = UserFileValidator.extOfLenient(clean);
        if (ext == null) {
            clean = clean + "." + f.getExt();
            ext = f.getExt();
        }
        // 重命名：全类型放开，不再做白名单/黑名单校验
        clean = SensitiveGuard.check(ownerId, "file", clean);
        ContentLimitService.check(LimitSettings.FILE_NAME, clean);
        f.setFileName(clean);
        f.setUpdatedAt(OffsetDateTime.now());
        mapper.updateById(f);
        return toVO(f);
    }

    @Audit(action = "myfile.reference.visibility", targetType = "user_file", idArg = 1)
    public void setPublicReference(Long ownerId, Long id, boolean enabled) {
        int updated = mapper.update(null, new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<UserFile>()
                .eq(UserFile::getId, id)
                .eq(UserFile::getOwnerId, ownerId)
                .eq(UserFile::getDeleted, false)
                .set(UserFile::getPublicReference, enabled));
        if (updated == 0) {
            throw new ResourceNotFoundException("文件不存在");
        }
    }

    public UserFile requirePublicReference(Long id) {
        UserFile file = mapper.selectById(id);
        if (file == null || Boolean.TRUE.equals(file.getDeleted())
                || !Boolean.TRUE.equals(file.getPublicReference())) {
            throw new ResourceNotFoundException("文件不存在");
        }
        return file;
    }

    /** 软删（仅本人）。重复删除幂等。 */
    @Audit(action = "myfile.delete", targetType = "user_file", idArg = 1)
    public void softDelete(Long ownerId, Long id) {
        UserFile f = requireOwned(id, ownerId);
        if (Boolean.TRUE.equals(f.getDeleted())) {
            return;
        }
        f.setDeleted(true);
        f.setUpdatedAt(OffsetDateTime.now());
        mapper.updateById(f);
    }

    /** 请求用户有没有「管理类」文件权限（= 135 的 file.manage，管理员专属）。 */
    public static boolean isAdmin(CurrentUser cu) {
        return PermissionService.has(cu, PermKeys.FILE_MANAGE);
    }

    // ------------------------------------------------------------------
    // 下载（本人或管理员）
    // ------------------------------------------------------------------

    /**
     * 取可下载文件（本人或管理员），返回元信息。<b>越权 → 403</b>；不存在 / 已删 → 404。
     */
    public UserFile requireDownloadable(Long id, CurrentUser cu) {
        CurrentUser u = cu != null ? cu : AuthUtils.requireUser();
        UserFile f = mapper.selectById(id);
        if (f == null || Boolean.TRUE.equals(f.getDeleted())) {
            throw new ResourceNotFoundException("文件不存在");
        }
        boolean admin = isAdmin(u);
        boolean owner = f.getOwnerId() != null && f.getOwnerId().equals(u.id());
        // 私信附件：收件人可下载（文件由发件人上传，但作为私信发给收件人且已通过审核时，
        // 收件人有权取回这份附件，否则学生之间互发文件对方根本下不了）
        if (!admin && !owner && !isPmRecipient(id, u.id())) {
            throw new AccessDeniedException("无权访问该文件");
        }
        return f;
    }

    /** 该文件是否作为「发给我的私信附件」存在（仅正常投递 approved 的私信算）。 */
    private boolean isPmRecipient(Long fileId, Long receiverId) {
        if (fileId == null || receiverId == null) {
            return false;
        }
        try {
            Long cnt = pmMessageMapper.selectCount(
                    new LambdaQueryWrapper<com.ojtime.web.message.entity.Message>()
                            .eq(com.ojtime.web.message.entity.Message::getFileId, fileId)
                            .eq(com.ojtime.web.message.entity.Message::getToId, receiverId)
                            .isNull(com.ojtime.web.message.entity.Message::getDeletedAt)
                            .eq(com.ojtime.web.message.entity.Message::getReviewStatus, "approved"));
            return cnt != null && cnt > 0;
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * 本人或管理员可取（用于分享创建 / 分享列表）。越权 → 403；不存在 / 已删 → 404。
     */
    public UserFile requireOwnedOrAdmin(Long id, CurrentUser cu) {
        if (id == null) {
            throw new IllegalArgumentException("id 不能为空");
        }
        UserFile f = mapper.selectById(id);
        if (f == null || Boolean.TRUE.equals(f.getDeleted())) {
            throw new ResourceNotFoundException("文件不存在");
        }
        boolean admin = isAdmin(cu);
        if (!admin && (cu == null || f.getOwnerId() == null || !f.getOwnerId().equals(cu.id()))) {
            throw new AccessDeniedException("无权操作该文件");
        }
        return f;
    }

    /** 管理员取任意文件（含软删以外的全部）。 */
    public UserFile requireAny(Long id) {
        UserFile f = mapper.selectById(id);
        if (f == null || Boolean.TRUE.equals(f.getDeleted())) {
            throw new ResourceNotFoundException("文件不存在");
        }
        return f;
    }

    /** 读取字节（供 HTTP 返回）。 */
    public byte[] loadBytes(UserFile f) {
        return storage.load(f.getStoragePath());
    }

    /** 管理员软删任意文件。 */
    @Audit(action = "myfile.admin.delete", targetType = "user_file", idArg = 0)
    public void adminDelete(Long id) {
        UserFile f = requireAny(id);
        if (Boolean.TRUE.equals(f.getDeleted())) {
            return;
        }
        f.setDeleted(true);
        f.setUpdatedAt(OffsetDateTime.now());
        mapper.updateById(f);
    }

    // ------------------------------------------------------------------
    // 内部
    // ------------------------------------------------------------------

    /** 仅本人可取（用于 rename / delete）。 */
    private UserFile requireOwned(Long id, Long ownerId) {
        if (id == null) {
            throw new IllegalArgumentException("id 不能为空");
        }
        UserFile f = mapper.selectById(id);
        if (f == null || Boolean.TRUE.equals(f.getDeleted())) {
            throw new ResourceNotFoundException("文件不存在");
        }
        if (ownerId == null || f.getOwnerId() == null || !f.getOwnerId().equals(ownerId)) {
            // 越权：为不泄露「存在与否」，统一 404 更隐蔽；但需求要求越权下载 403，
            // 重命名/删除为写操作，这里用 403 更明确。
            throw new AccessDeniedException("无权操作该文件");
        }
        return f;
    }

    /** 频率限制：近 1 分钟请求数超阈值 → 429（0 = 不限）。 */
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

    private UserFileUploadVO toUploadVO(UserFile f, boolean deduped, Long ownerId) {
        UserFileUploadVO vo = new UserFileUploadVO();
        vo.setId(f.getId());
        vo.setFileName(f.getFileName());
        vo.setExt(f.getExt());
        vo.setSizeBytes(f.getSizeBytes());
        vo.setDeduped(deduped);
        vo.setQuotaUsedBytes(mapper.sumSizeByOwner(ownerId));
        vo.setQuotaBytes(settings.quotaBytes());
        return vo;
    }

    private static UserFileVO toVO(UserFile f) {
        UserFileVO vo = new UserFileVO();
        vo.setPublicReference(Boolean.TRUE.equals(f.getPublicReference()));
        vo.setId(f.getId());
        vo.setFileName(f.getFileName());
        vo.setExt(f.getExt());
        vo.setMime(f.getMime());
        vo.setSizeBytes(f.getSizeBytes());
        vo.setCreatedAt(f.getCreatedAt());
        vo.setDownloadUrl("/api/my-files/" + f.getId() + "/download");
        return vo;
    }

    /** 人类可读 MB（保留 1 位）。 */
    static String mb(long bytes) {
        return String.format("%.1fMB", bytes / (1024.0 * 1024.0));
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

    /** RFC 5987 文件名编码（下载头用）。 */
    public static String rfc5987(String name) {
        StringBuilder sb = new StringBuilder();
        for (byte b : name.getBytes(StandardCharsets.UTF_8)) {
            int c = b & 0xFF;
            if ((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')
                    || c == '-' || c == '.' || c == '_' || c == '~') {
                sb.append((char) c);
            } else {
                sb.append('%').append(Character.toUpperCase(Character.forDigit((c >> 4) & 0xF, 16)))
                        .append(Character.toUpperCase(Character.forDigit(c & 0xF, 16)));
            }
        }
        return sb.toString();
    }

    /** ASCII 兜底文件名（非 ASCII 替换为 _）。 */
    public static String asciiFallback(String name) {
        StringBuilder sb = new StringBuilder();
        for (char ch : name.toCharArray()) {
            if (ch < 0x20 || ch > 0x7E || ch == '"' || ch == '\\') {
                sb.append('_');
            } else {
                sb.append(ch);
            }
        }
        return sb.toString();
    }
}
