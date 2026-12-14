package com.ojtime.web.myfile.controller;

import com.ojtime.web.common.ApiResult;
import com.ojtime.web.myfile.dto.SharePublicInfoVO;
import com.ojtime.web.myfile.service.UserFileShareService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 分享链接<b>公开</b>访问（136，{@code /api/s/**}，<b>无需登录</b>）。
 *
 * <ul>
 *   <li>{@code GET /api/s/{token}/info} —— 展示用元信息（文件名 / 大小 / 上传者）</li>
 *   <li>{@code GET /api/s/{token}}      —— 下载（附件、octet-stream、nosniff）</li>
 * </ul>
 *
 * <p>SecurityConfig 中 {@code GET /api/s/**} 必须 permitAll；RealnameGateFilter 的
 * 基础白名单也必须含 {@code /api/s}（否则未实名但已登录的用户打不开分享链接）。
 * token 不存在 / 已撤销 / 已过期 / 文件已软删 → <b>404（统一文案，不区分）</b>。</p>
 */
@RestController
@RequestMapping("/api/s")
public class ShareController {

    private final UserFileShareService shareService;
    private final com.ojtime.web.myfile.service.UserFileService fileService;

    public ShareController(UserFileShareService shareService,
                           com.ojtime.web.myfile.service.UserFileService fileService) {
        this.shareService = shareService;
        this.fileService = fileService;
    }

    @GetMapping("/file/{id}")
    public ResponseEntity<byte[]> downloadPublicReference(@PathVariable Long id) {
        var file = fileService.requirePublicReference(id);
        return MyFileController.binaryResponse(file.getFileName(), fileService.loadBytes(file));
    }

    /** 公开分享信息（不含 file_id / storage_path）。 */
    @GetMapping("/{token}/info")
    public ApiResult<SharePublicInfoVO> info(@PathVariable String token) {
        return ApiResult.ok(shareService.publicInfo(token));
    }

    /** 公开下载。 */
    @GetMapping("/{token}")
    public ResponseEntity<byte[]> download(@PathVariable String token) {
        UserFileShareService.ShareDownload d = shareService.download(token);
        return MyFileController.binaryResponse(d.file().getFileName(), d.bytes());
    }
}
