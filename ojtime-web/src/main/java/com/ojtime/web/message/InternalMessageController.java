package com.ojtime.web.message;

import com.ojtime.web.common.ApiResult;
import com.ojtime.web.myfile.service.UserFileService;
import com.ojtime.web.setting.SystemSettingService;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 内部接口：站长从 QQ 回复站内信（以站长身份发私信）。
 *
 * <p>鉴权：请求体 secret 必须等于系统设置 {@code pmforward.replySecret}（非空）。
 * 该接口在 SecurityConfig 中 permitAll 放行，安全性完全依赖 secret。</p>
 */
@RestController
@RequestMapping("/api/internal")
public class InternalMessageController {

    private final MessageService messageService;
    private final SystemSettingService settingService;
    private final UserFileService userFileService;

    public InternalMessageController(MessageService messageService, SystemSettingService settingService,
                                     UserFileService userFileService) {
        this.messageService = messageService;
        this.settingService = settingService;
        this.userFileService = userFileService;
    }

    /**
     * 以「最后一个给站长发私信的人」为收件人回复站内信。
     * body: { secret, content } → 自动找最近发件人。
     * 或 body: { secret, toUserId, content } → 指定收件人。
     */
    @PostMapping("/pm-reply")
    public ApiResult<Map<String, Object>> pmReply(@RequestBody Map<String, Object> body) {
        String secret = str(body.get("secret"));
        String expected = settingService.getRaw("pmforward.replySecret");
        if (expected == null || expected.isBlank() || !expected.equals(secret)) {
            throw new IllegalArgumentException("密钥错误");
        }
        Long toUserId = null;
        Object toObj = body.get("toUserId");
        if (toObj != null) {
            try { toUserId = Long.parseLong(String.valueOf(toObj).trim()); }
            catch (NumberFormatException e) { throw new IllegalArgumentException("toUserId 非法"); }
        }
        String content = str(body.get("content"));
        // 未指定收件人 → 找最近给站长发私信的发起人（uid=2 的最近一条 from_id）
        if (toUserId == null) {
            toUserId = messageService.latestSenderToOwner();
            if (toUserId == null) {
                throw new IllegalArgumentException("没有找到最近发信人");
            }
        }
        Long ownerId = messageService.ownerUserId();
        if (ownerId == null) {
            throw new IllegalArgumentException("站长账号不存在");
        }
        Long msgId = messageService.sendAsUser(ownerId, toUserId, content);
        return ApiResult.ok(Map.of("ok", true, "messageId", msgId, "toUserId", toUserId));
    }

    /**
     * 内部接口：站长从 QQ 发图片 / 文件给站内收件人。
     *
     * <p>流程：先把文件落到站长的 {@code user_file}（配额、文件名等按上传链路处理），
     * 再以站长身份发一条带附件的私信。</p>
     *
     * <p>鉴权同 {@link #pmReply}。支持两种方式：
     * <ul>
     *   <li>直接传文件：{@code multipart/form-data}，字段 {@code secret}、{@code toUserId}（可选）、{@code content}（可选）、{@code file}</li>
     *   <li>传已有文件 id：JSON {@code { secret, toUserId?, content?, fileId }}（适合 QQ 侧先下载再转存的场景）</li>
     * </ul></p>
     */
    @PostMapping(value = "/pm-file", consumes = org.springframework.http.MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResult<Map<String, Object>> pmSendFile(
            @org.springframework.web.bind.annotation.RequestParam("secret") String secret,
            @org.springframework.web.bind.annotation.RequestParam(value = "toUserId", required = false) Long toUserId,
            @org.springframework.web.bind.annotation.RequestParam(value = "content", required = false) String content,
            @org.springframework.web.bind.annotation.RequestParam(value = "file", required = false) org.springframework.web.multipart.MultipartFile file) {
        String expected = settingService.getRaw("pmforward.replySecret");
        if (expected == null || expected.isBlank() || !expected.equals(secret)) {
            throw new IllegalArgumentException("密钥错误");
        }
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("请上传文件");
        }
        Long ownerId = messageService.ownerUserId();
        if (ownerId == null) {
            throw new IllegalArgumentException("站长账号不存在");
        }
        Long target = toUserId != null ? toUserId : messageService.latestSenderToOwner();
        if (target == null) {
            throw new IllegalArgumentException("没有找到最近发信人");
        }
        var uploaded = userFileService.upload(ownerId, file);
        Long msgId = messageService.sendAsUser(ownerId, target, content == null ? "" : content,
                uploaded.getId());
        return ApiResult.ok(Map.of("ok", true, "messageId", msgId, "toUserId", target,
                "fileId", uploaded.getId(), "fileName", uploaded.getFileName()));
    }

    private static String str(Object o) {
        return o == null ? "" : String.valueOf(o);
    }
}
