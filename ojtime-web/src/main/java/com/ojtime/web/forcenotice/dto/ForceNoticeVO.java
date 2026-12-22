package com.ojtime.web.forcenotice.dto;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 强制弹窗消息 VO（前端展示用）。
 */
public class ForceNoticeVO {

    private Long id;

    private String title;

    private String content;

    /** 发送者展示名（真实姓名优先，其次用户名） */
    private String senderName;
    private Long senderId;

    /** all / clazz / user */
    private String targetType;

    /** 定向对象 id 列表（clazz/user 时有值，all 时为空） */
    private List<Long> targetIds;

    /** normal / urgent */
    private String level;

    private Long contestId;

    /** 关联比赛名称（contestId 有值时填充） */
    private String contestTitle;

    private OffsetDateTime createdAt;

    private OffsetDateTime expiresAt;

    /** 当前用户是否已确认 */
    private boolean read;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getContent() {
        return content;
    }

    public void setContent(String content) {
        this.content = content;
    }

    public Long getSenderId() {
        return senderId;
    }

    public void setSenderId(Long senderId) {
        this.senderId = senderId;
    }

    public String getSenderName() {
        return senderName;
    }

    public void setSenderName(String senderName) {
        this.senderName = senderName;
    }

    public String getTargetType() {
        return targetType;
    }

    public void setTargetType(String targetType) {
        this.targetType = targetType;
    }

    public List<Long> getTargetIds() {
        return targetIds;
    }

    public void setTargetIds(List<Long> targetIds) {
        this.targetIds = targetIds;
    }

    public String getLevel() {
        return level;
    }

    public void setLevel(String level) {
        this.level = level;
    }

    public Long getContestId() {
        return contestId;
    }

    public void setContestId(Long contestId) {
        this.contestId = contestId;
    }

    public String getContestTitle() {
        return contestTitle;
    }

    public void setContestTitle(String contestTitle) {
        this.contestTitle = contestTitle;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(OffsetDateTime createdAt) {
        this.createdAt = createdAt;
    }

    public OffsetDateTime getExpiresAt() {
        return expiresAt;
    }

    public void setExpiresAt(OffsetDateTime expiresAt) {
        this.expiresAt = expiresAt;
    }

    public boolean isRead() {
        return read;
    }

    public void setRead(boolean read) {
        this.read = read;
    }
}
