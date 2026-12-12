package com.ojtime.web.report;

import com.ojtime.web.common.ResourceNotFoundException;
import com.ojtime.web.file.mapper.FileObjectMapper;
import com.ojtime.web.file.service.FileService;
import com.ojtime.web.message.mapper.MessageMapper;
import com.ojtime.web.myfile.mapper.UserFileMapper;
import com.ojtime.web.myfile.service.UserFilePreview;
import com.ojtime.web.myfile.service.UserFileService;
import com.ojtime.web.report.mapper.ReportMapper;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Set;
import java.util.regex.Pattern;

@RestController
@RequestMapping("/api/admin/reports")
public class ReportImageController {
    private static final Set<String> IMAGE_EXTENSIONS = Set.of("png", "jpg", "jpeg", "gif", "webp", "bmp", "avif");

    private final ReportService service;
    private final ReportMapper reports;
    private final MessageMapper messages;
    private final FileObjectMapper images;
    private final FileService files;
    private final UserFileMapper userFiles;
    private final UserFileService storage;

    public ReportImageController(ReportService service, ReportMapper reports, MessageMapper messages,
                                 FileObjectMapper images, FileService files, UserFileMapper userFiles,
                                 UserFileService storage) {
        this.service = service;
        this.reports = reports;
        this.messages = messages;
        this.images = images;
        this.files = files;
        this.userFiles = userFiles;
        this.storage = storage;
    }

    @GetMapping("/{id}/image")
    public ResponseEntity<byte[]> image(@PathVariable Long id, @RequestParam(required = false) Long fileId) {
        var target = service.targetContent(id);
        if (fileId != null) {
            Pattern path = Pattern.compile("(?<![\\w./:@-])(?:(?i:https?://(?:www\\.)?ojtime\\.com))?/?api/files/"
                    + fileId + "(?=[\\s<>\"')\\],，。?#]|$)");
            if (target.text() == null || !path.matcher(target.text()).find()) throw missing();
            var file = images.selectById(fileId);
            if (file == null || !isImage(file.getExt())) throw missing();
            return UserFilePreview.inlineResponse("image." + file.getExt(), file.getExt(), files.loadBytes(fileId));
        }
        var report = reports.selectById(id);
        if (report == null || !"pm".equals(report.getTargetType())) throw missing();
        var message = messages.selectById(report.getTargetId());
        if (message == null || message.getFileId() == null) throw missing();
        var file = userFiles.selectById(message.getFileId());
        if (file == null || Boolean.TRUE.equals(file.getDeleted()) || !isImage(file.getExt())) throw missing();
        return UserFilePreview.inlineResponse(file.getFileName(), file.getExt(), storage.loadBytes(file));
    }

    private static boolean isImage(String extension) {
        return extension != null && IMAGE_EXTENSIONS.contains(extension.toLowerCase(java.util.Locale.ROOT));
    }

    private static ResourceNotFoundException missing() {
        return new ResourceNotFoundException("举报图片不存在或不可预览");
    }
}
