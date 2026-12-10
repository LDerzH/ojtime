package com.ojtime.web.forcenotice.entity;

import com.baomidou.mybatisplus.annotation.TableName;

import java.time.OffsetDateTime;

/**
 * 强制弹窗消息的已读确认记录。
 *
 * <p>用户点「我已知晓」后写入，同一用户同一消息只弹一次。</p>
 */
@TableName("force_notice_read")
public class ForceNoticeRead {

    private Long noticeId;

    private Long userId;

    private OffsetDateTime readAt;

    public Long getNoticeId() {
        return noticeId;
    }

    public void setNoticeId(Long noticeId) {
        this.noticeId = noticeId;
    }

    public Long getUserId() {
        return userId;
    }

    public void setUserId(Long userId) {
        this.userId = userId;
    }

    public OffsetDateTime getReadAt() {
        return readAt;
    }

    public void setReadAt(OffsetDateTime readAt) {
        this.readAt = readAt;
    }
}
