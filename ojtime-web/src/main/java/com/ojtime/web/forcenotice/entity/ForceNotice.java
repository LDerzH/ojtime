package com.ojtime.web.forcenotice.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.OffsetDateTime;

/**
 * 强制弹窗消息（独立于公告）。
 *
 * <p>用于赛时修正说明、教师/管理员群发重要通知等场景：用户收到后必须点
 * 「我已知晓」才能关闭，不能点遮罩或按 ESC 关闭。</p>
 *
 * <p>定向规则由 {@code targetType} + {@code targetIds} 决定：</p>
 * <ul>
 *   <li>{@code all}：全体用户（{@code targetIds} 为空）</li>
 *   <li>{@code clazz}：指定班级，{@code targetIds} 为班级 id 的 JSON 数组</li>
 *   <li>{@code user}：指定用户，{@code targetIds} 为用户 id 的 JSON 数组</li>
 * </ul>
 */
@TableName("force_notice")
public class ForceNotice {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String title;

    private String content;

    private Long senderId;

    /** all / clazz / user */
    private String targetType;

    /** JSON 数组字符串（clazz/user 时有值） */
    private String targetIds;

    /** normal / urgent（urgent 为赛时等重要消息，前端红框强调） */
    private String level;

    /** 关联比赛 id（赛时公告时有值） */
    private Long contestId;

    private OffsetDateTime createdAt;

    private OffsetDateTime expiresAt;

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

    public String getTargetType() {
        return targetType;
    }

    public void setTargetType(String targetType) {
        this.targetType = targetType;
    }

    public String getTargetIds() {
        return targetIds;
    }

    public void setTargetIds(String targetIds) {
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
}
