package com.ojtime.web.contest.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.OffsetDateTime;

/**
 * 比赛公告。
 *
 * <p>比赛进行中由管理员发布；{@code isUrgent=true} 的公告除展示在比赛页外，
 * 还会向所有参赛者下发<b>强制弹窗</b>（force_notice）。</p>
 */
@TableName("contest_announcement")
public class ContestAnnouncement {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long contestId;

    private String title;

    private String content;

    /** 是否重要（赛时修正说明等）：为 true 时同时下发强制弹窗 */
    private Boolean isUrgent;

    private Long senderId;

    private OffsetDateTime createdAt;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getContestId() {
        return contestId;
    }

    public void setContestId(Long contestId) {
        this.contestId = contestId;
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

    public Boolean getIsUrgent() {
        return isUrgent;
    }

    public void setIsUrgent(Boolean isUrgent) {
        this.isUrgent = isUrgent;
    }

    public Long getSenderId() {
        return senderId;
    }

    public void setSenderId(Long senderId) {
        this.senderId = senderId;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(OffsetDateTime createdAt) {
        this.createdAt = createdAt;
    }
}
