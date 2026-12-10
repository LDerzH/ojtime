package com.ojtime.web.message;

import com.ojtime.web.myfile.entity.UserFile;

import java.util.Locale;

/**
 * 私信模块共享小工具（转发文案 / MIME 判断 / 文件大小格式化）。
 *
 * <p>单聊 {@link MessageService} 与群聊 {@link PmConversationService} 共用同一套口径，
 * 避免私有方法重复。</p>
 */
final class MessageServiceSupport {

    private MessageServiceSupport() {
    }

    /**
     * 组装转发给站长 QQ 的内容：文件消息显示「[文件] 文件名」，文字在下面。
     */
    static String buildForwardContent(String content, boolean hasFile, UserFile file) {
        if (!hasFile || file == null) {
            return content;
        }
        StringBuilder sb = new StringBuilder();
        sb.append("[文件] ").append(file.getFileName());
        if (file.getSizeBytes() != null) {
            sb.append(" (").append(formatSize(file.getSizeBytes())).append(")");
        }
        if (content != null && !content.isEmpty()) {
            sb.append("\n\n").append(content);
        }
        return sb.toString();
    }

    /** 是否图片 MIME（用于让 QQ 侧按图片而非文件发送）。 */
    static boolean isImageMime(String mime) {
        return mime != null && mime.toLowerCase(Locale.ROOT).startsWith("image/");
    }

    /** 人类可读文件大小。 */
    static String formatSize(long bytes) {
        if (bytes < 1024) return bytes + "B";
        if (bytes < 1024 * 1024) return String.format("%.1fKB", bytes / 1024.0);
        if (bytes < 1024L * 1024 * 1024) return String.format("%.1fMB", bytes / (1024.0 * 1024));
        return String.format("%.2fGB", bytes / (1024.0 * 1024 * 1024));
    }
}
