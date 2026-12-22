package com.ojtime.web.myfile.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.ojtime.web.audit.Audit;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.common.ResourceNotFoundException;
import com.ojtime.web.myfile.dto.SharePublicInfoVO;
import com.ojtime.web.myfile.dto.UserFileShareVO;
import com.ojtime.web.myfile.entity.UserFile;
import com.ojtime.web.myfile.entity.UserFileShare;
import com.ojtime.web.myfile.mapper.UserFileMapper;
import com.ojtime.web.myfile.mapper.UserFileShareMapper;
import com.ojtime.web.record.entity.User;
import com.ojtime.web.record.mapper.UserMapper;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.time.OffsetDateTime;
import java.util.HexFormat;
import java.util.List;

/**
 * 文件分享服务（136 · 方案 B：随机 token 链接分享）。
 *
 * <ul>
 *   <li>{@link #create} —— 生成分享链接（owner 或管理员）；token = {@link SecureRandom} 128bit → 32 位 hex</li>
 *   <li>{@link #listByFile} —— 该文件的分享列表（owner 或管理员）</li>
 *   <li>{@link #revoke} —— 撤销（owner 或管理员）；撤销即时失效</li>
 *   <li>{@link #publicInfo} / {@link #download} —— <b>公开</b>（无需登录）；token 无效/撤销/过期/文件已删 → 404（不区分原因）</li>
 * </ul>
 *
 * <p><b>不泄露</b>：外部只见 token；file_id / storage_path 一律不出现在公开返回里。</p>
 */
@Service
public class UserFileShareService {

    /** 无效 / 已撤销 / 已过期 / 文件已删——统一文案（不区分，避免探测）。 */
    public static final String INVALID = "分享链接不存在或已失效";

    private static final int DEFAULT_EXPIRE_DAYS = 7;
    private static final int MAX_EXPIRE_DAYS = 3650;

    private final UserFileShareMapper shareMapper;
    private final UserFileMapper fileMapper;
    private final UserFileStorageService storage;
    private final UserFileService fileService;
    private final UserMapper userMapper;

    private final SecureRandom random = new SecureRandom();

    public UserFileShareService(UserFileShareMapper shareMapper,
                                UserFileMapper fileMapper,
                                UserFileStorageService storage,
                                UserFileService fileService,
                                UserMapper userMapper) {
        this.shareMapper = shareMapper;
        this.fileMapper = fileMapper;
        this.storage = storage;
        this.fileService = fileService;
        this.userMapper = userMapper;
    }

    // ------------------------------------------------------------------
    // 生成 / 列表 / 撤销（需登录 + owner/管理员）
    // ------------------------------------------------------------------

    /**
     * 生成分享链接。同一文件可生成多条（各自独立有效期），不复用。
     *
     * @param expireDays 有效天数（默认 7；0 = 永久；上限 3650）
     */
    @Audit(action = "myfile.share", targetType = "user_file_share")
    public UserFileShareVO create(Long fileId, Integer expireDays, CurrentUser cu) {
        UserFile f = fileService.requireOwnedOrAdmin(fileId, cu);
        int days = expireDays == null ? DEFAULT_EXPIRE_DAYS : expireDays;
        if (days < 0) {
            days = DEFAULT_EXPIRE_DAYS;
        }
        if (days > MAX_EXPIRE_DAYS) {
            days = MAX_EXPIRE_DAYS;
        }
        OffsetDateTime expireAt = days == 0 ? null : OffsetDateTime.now().plusDays(days);

        UserFileShare s = new UserFileShare();
        s.setFileId(f.getId());
        s.setOwnerId(f.getOwnerId());
        s.setExpireAt(expireAt);
        s.setDownloadCount(0L);
        s.setRevoked(false);
        s.setCreatedAt(OffsetDateTime.now());
        for (int attempt = 0; attempt < 5; attempt++) {
            s.setToken(newToken());
            try {
                shareMapper.insert(s);
                return toVO(s);
            } catch (DuplicateKeyException e) {
                // token 撞车（概率极低）：换一个重试
            }
        }
        throw new IllegalStateException("生成分享链接失败，请重试");
    }

    /** 某文件的分享列表（owner 或管理员）。 */
    public List<UserFileShareVO> listByFile(Long fileId, CurrentUser cu) {
        UserFile f = fileService.requireOwnedOrAdmin(fileId, cu);
        return sharesOf(f.getId());
    }

    /**
     * 管理端：任意文件的分享列表（137，{@code file.manage} 在 controller 层校验，本方法不校验归属）。
     */
    public List<UserFileShareVO> adminListByFile(Long fileId) {
        if (fileId == null) {
            throw new IllegalArgumentException("id 不能为空");
        }
        UserFile f = fileMapper.selectById(fileId);
        if (f == null || Boolean.TRUE.equals(f.getDeleted())) {
            throw new ResourceNotFoundException("文件不存在");
        }
        return sharesOf(f.getId());
    }

    private List<UserFileShareVO> sharesOf(Long fileId) {
        return shareMapper.selectList(new LambdaQueryWrapper<UserFileShare>()
                        .eq(UserFileShare::getFileId, fileId)
                        .orderByDesc(UserFileShare::getId))
                .stream().map(UserFileShareService::toVO).toList();
    }

    /** 撤销分享（owner 或管理员）。撤销后立即失效；重复撤销幂等。 */
    @Audit(action = "myfile.share.revoke", targetType = "user_file_share", idArg = 0)
    public void revoke(Long shareId, CurrentUser cu) {
        UserFileShare s = shareMapper.selectById(shareId);
        if (s == null) {
            throw new ResourceNotFoundException("分享不存在");
        }
        boolean admin = UserFileService.isAdmin(cu);
        if (!admin && (cu == null || s.getOwnerId() == null || !s.getOwnerId().equals(cu.id()))) {
            throw new AccessDeniedException("无权撤销该分享");
        }
        if (Boolean.TRUE.equals(s.getRevoked())) {
            return;
        }
        s.setRevoked(true);
        shareMapper.updateById(s);
    }

    // ------------------------------------------------------------------
    // 公开访问（无需登录）
    // ------------------------------------------------------------------

    /** 公开分享信息（文件名 / 大小 / 上传者；不含 file_id / storage_path）。 */
    public SharePublicInfoVO publicInfo(String token) {
        UserFileShare s = requireActive(token);
        UserFile f = requireAliveFile(s);
        SharePublicInfoVO vo = new SharePublicInfoVO();
        vo.setFileName(f.getFileName());
        vo.setSizeBytes(f.getSizeBytes());
        vo.setExt(f.getExt());
        vo.setUploadedAt(f.getCreatedAt());
        vo.setExpireAt(s.getExpireAt());
        User u = userMapper.selectById(f.getOwnerId());
        vo.setUploaderId(u == null ? null : u.getId());
        vo.setUploaderName(u == null ? null : u.getUsername());
        return vo;
    }

    /** 公开下载：命中则计数 +1、刷新时间，返回文件字节。 */
    public ShareDownload download(String token) {
        UserFileShare s = requireActive(token);
        UserFile f = requireAliveFile(s);
        byte[] bytes = storage.load(f.getStoragePath());
        shareMapper.incrementDownload(s.getId());
        return new ShareDownload(f, bytes);
    }

    // ------------------------------------------------------------------
    // 内部
    // ------------------------------------------------------------------

    private UserFileShare requireActive(String token) {
        if (token == null || token.isBlank()) {
            throw new ResourceNotFoundException(INVALID);
        }
        UserFileShare s = shareMapper.selectByToken(token.trim());
        if (s == null || Boolean.TRUE.equals(s.getRevoked())) {
            throw new ResourceNotFoundException(INVALID);
        }
        if (s.getExpireAt() != null && s.getExpireAt().isBefore(OffsetDateTime.now())) {
            throw new ResourceNotFoundException(INVALID);
        }
        return s;
    }

    private UserFile requireAliveFile(UserFileShare s) {
        UserFile f = fileMapper.selectById(s.getFileId());
        if (f == null || Boolean.TRUE.equals(f.getDeleted())) {
            throw new ResourceNotFoundException(INVALID);
        }
        return f;
    }

    /** token：16 随机字节 → 32 位 hex（128 bit）。 */
    private String newToken() {
        byte[] b = new byte[16];
        random.nextBytes(b);
        return HexFormat.of().formatHex(b);
    }

    private static UserFileShareVO toVO(UserFileShare s) {
        UserFileShareVO vo = new UserFileShareVO();
        vo.setId(s.getId());
        vo.setToken(s.getToken());
        vo.setUrl("/s/" + s.getToken());
        vo.setExpireAt(s.getExpireAt());
        vo.setDownloadCount(s.getDownloadCount() == null ? 0L : s.getDownloadCount());
        vo.setLastDownloadAt(s.getLastDownloadAt());
        vo.setRevoked(s.getRevoked());
        vo.setCreatedAt(s.getCreatedAt());
        boolean active = !Boolean.TRUE.equals(s.getRevoked())
                && (s.getExpireAt() == null || s.getExpireAt().isAfter(OffsetDateTime.now()));
        vo.setActive(active);
        return vo;
    }

    /** 下载载荷（文件元信息 + 字节）。 */
    public record ShareDownload(UserFile file, byte[] bytes) {
    }
}
