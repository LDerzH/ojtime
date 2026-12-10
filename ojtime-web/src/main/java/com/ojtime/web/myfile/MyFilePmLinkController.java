package com.ojtime.web.myfile;

import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.common.ResourceNotFoundException;
import com.ojtime.web.message.entity.Message;
import com.ojtime.web.message.mapper.MessageMapper;
import com.ojtime.web.myfile.controller.MyFileController;
import com.ojtime.web.myfile.entity.UserFile;
import com.ojtime.web.myfile.mapper.UserFileMapper;
import com.ojtime.web.myfile.service.UserFilePreview;
import com.ojtime.web.myfile.service.UserFileService;
import com.ojtime.web.file.entity.FileObject;
import com.ojtime.web.file.mapper.FileObjectMapper;
import com.ojtime.web.file.service.FileService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 私信内图片引用解析（2026-10-27 反馈修复）。
 *
 * <p>背景：私信正文支持 Markdown，用户写 {@code ![](/api/my-files/123)} 时浏览器会直接请求
 * {@code /api/my-files/123}，那里按「本人 / 已分享」校验（否则 403），于是收件人看不到图。</p>
 *
 * <p>做法：本接口 {@code GET /api/my-files/{id}/pm-image?messageId=} 只在
 * 「该文件是这条私信的附件 + 当前用户是收/发双方之一」时放行，inline 返回图片。
 * 前端 Markdown 渲染组件会把私信气泡内的这类图片地址改写成该接口
 * （见前端 MarkdownView 的 {@code pmMessageId} 属性）。</p>
 */
@RestController
@RequestMapping("/api/my-files")
public class MyFilePmLinkController {

    private final MessageMapper messageMapper;
    private final UserFileMapper userFileMapper;
    private final UserFileService userFileService;
    private final FileObjectMapper fileObjectMapper;
    private final FileService fileService;

    public MyFilePmLinkController(MessageMapper messageMapper,
                                  UserFileMapper userFileMapper,
                                  UserFileService userFileService,
                                  FileObjectMapper fileObjectMapper,
                                  FileService fileService) {
        this.messageMapper = messageMapper;
        this.userFileMapper = userFileMapper;
        this.userFileService = userFileService;
        this.fileObjectMapper = fileObjectMapper;
        this.fileService = fileService;
    }

    /** 私信内图片：仅私信收发双方可读该私信的附件。 */
    @GetMapping("/{id}/pm-image")
    public ResponseEntity<byte[]> pmImage(@PathVariable Long id,
                                          @RequestParam Long messageId) {
        CurrentUser cu = AuthUtils.requireUser();
        Message m = messageMapper.selectById(messageId);
        if (m == null || m.getDeletedAt() != null) {
            throw new ResourceNotFoundException("私信不存在");
        }
        boolean party = (m.getFromId() != null && m.getFromId().equals(cu.id()))
                || (m.getToId() != null && m.getToId().equals(cu.id()));
        if (!party || !id.equals(m.getFileId())) {
            throw new ResourceNotFoundException("文件不存在");
        }
        UserFile f = userFileMapper.selectById(id);
        if (f == null || Boolean.TRUE.equals(f.getDeleted())) {
            throw new ResourceNotFoundException("文件不存在");
        }
        byte[] bytes = userFileService.loadBytes(f);
        if (UserFilePreview.canInline(f.getExt())) {
            return UserFilePreview.inlineResponse(f.getFileName(), f.getExt(), bytes);
        }
        return MyFileController.binaryResponse(f.getFileName(), bytes);
    }

    /**
     * 私信内图片（通用文件表 {@code /api/files/{id}} 版本）：
     * 正文里写 {@code ![](/api/files/40)} 时图床文件默认不可被他人读取，这里在
     * 「收发双方之一 + 该 id 确实出现在这条私信正文里」时放行。
     * <p>注意校验是「消息内引用」而非严格关联：老数据没有 file_id 关联，只能按正文出现判定。</p>
     */
    @GetMapping("/pm-file/{id}")
    public ResponseEntity<byte[]> pmFile(@PathVariable Long id,
                                         @RequestParam Long messageId) {
        CurrentUser cu = AuthUtils.requireUser();
        Message m = messageMapper.selectById(messageId);
        if (m == null || m.getDeletedAt() != null) {
            throw new ResourceNotFoundException("私信不存在");
        }
        boolean party = (m.getFromId() != null && m.getFromId().equals(cu.id()))
                || (m.getToId() != null && m.getToId().equals(cu.id()));
        String content = m.getContent() == null ? "" : m.getContent();
        boolean referenced = content.contains("/api/files/" + id)
                || content.contains("/api/my-files/" + id)
                // 兼容早期没写前导斜杠的写法（api/files/160）
                || content.contains("api/files/" + id)
                || content.contains("api/my-files/" + id);
        if (!party || !referenced) {
            throw new ResourceNotFoundException("文件不存在");
        }
        FileObject fo = fileObjectMapper.selectById(id);
        if (fo == null) {
            throw new ResourceNotFoundException("文件不存在");
        }
        byte[] bytes = fileService.loadBytes(id);
        if (UserFilePreview.canInline(fo.getExt())) {
            return UserFilePreview.inlineResponse("file" + (fo.getExt() == null ? "" : "." + fo.getExt()),
                    fo.getExt(), bytes);
        }
        return ResponseEntity.ok()
                .header("Content-Type", fo.getMime() == null ? "application/octet-stream" : fo.getMime())
                .header("Cache-Control", "private, max-age=3600")
                .body(bytes);
    }
}
