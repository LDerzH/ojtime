package com.ojtime.web.message;

import com.ojtime.web.myfile.entity.UserFile;
import com.ojtime.web.myfile.mapper.UserFileMapper;
import com.ojtime.web.myfile.service.UserFileService;
import com.ojtime.web.myfile.service.UserFileStorageService;
import com.ojtime.web.setting.SystemSettingService;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Base64;

/**
 * 站内信附件「临时签名下载」接口（供 QQ 转发接收端拉取原图/原文件）。
 *
 * <p>背景：站内信附件默认只对收发双方可见，QQ 侧的转发端没有登录态，无法直接拉取。
 * 这里提供一个带 HMAC 签名 + 过期时间的只读链接：链接由转发方在转发时即时生成，
 * 有效期很短，且只能读这一个文件。</p>
 *
 * <p>链接格式：{@code /api/internal/pm-file/{fileId}?exp=<unix秒>&sig=<base64url-hmac>}。
 * 签名内容为 {@code fileId + "." + exp}，密钥取系统设置 {@code pmforward.replySecret}。</p>
 */
@RestController
@RequestMapping("/api/internal/pm-file")
public class PmFileLinkController {

    private final UserFileService userFileService;
    private final UserFileMapper userFileMapper;
    private final UserFileStorageService storageService;
    private final SystemSettingService settingService;

    public PmFileLinkController(UserFileService userFileService,
                                UserFileMapper userFileMapper,
                                UserFileStorageService storageService,
                                SystemSettingService settingService) {
        this.userFileService = userFileService;
        this.userFileMapper = userFileMapper;
        this.storageService = storageService;
        this.settingService = settingService;
    }

    /** 生成签名（供 PmForwardService 拼链接）。 */
    public static String sign(String secret, Long fileId, long exp) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] raw = mac.doFinal((fileId + "." + exp).getBytes(StandardCharsets.UTF_8));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
        } catch (Exception e) {
            throw new IllegalStateException("签名失败", e);
        }
    }

    /**
     * GET /api/internal/pm-file/{fileId}?exp=&sig= 临时下载站内信附件。
     *
     * <p>校验：签名正确且未过期。仅返回文件内容，不泄露其他信息。</p>
     */
    @GetMapping("/{fileId}")
    public ResponseEntity<Resource> download(@PathVariable Long fileId,
                                             @RequestParam long exp,
                                             @RequestParam String sig) throws Exception {
        String secret = settingService.getRaw("pmforward.replySecret");
        if (secret == null || secret.isBlank()) {
            return ResponseEntity.status(403).build();
        }
        if (Instant.now().getEpochSecond() > exp) {
            return ResponseEntity.status(410).build();
        }
        String expect = sign(secret.trim(), fileId, exp);
        // 定长比较，避免时序侧信道
        if (!MessageDigest.isEqual(expect.getBytes(StandardCharsets.UTF_8),
                sig.getBytes(StandardCharsets.UTF_8))) {
            return ResponseEntity.status(403).build();
        }

        UserFile f = userFileMapper.selectById(fileId);
        if (f == null || Boolean.TRUE.equals(f.getDeleted()) || f.getStoragePath() == null) {
            return ResponseEntity.notFound().build();
        }
        Path p = storageService.rootDir().resolve(f.getStoragePath()).normalize();
        if (!Files.isReadable(p)) {
            return ResponseEntity.notFound().build();
        }
        String mime = f.getMime() == null || f.getMime().isBlank()
                ? MediaType.APPLICATION_OCTET_STREAM_VALUE : f.getMime();
        String name = f.getFileName() == null ? ("file-" + fileId) : f.getFileName();
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(mime))
                .contentLength(Files.size(p))
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        "inline; filename*=UTF-8''" + java.net.URLEncoder.encode(name, StandardCharsets.UTF_8))
                .body(new FileSystemResource(p));
    }
}
