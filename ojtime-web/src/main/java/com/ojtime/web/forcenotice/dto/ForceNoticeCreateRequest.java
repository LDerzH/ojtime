package com.ojtime.web.forcenotice.dto;

import java.util.List;

/**
 * 发送强制弹窗消息的请求体（教师/管理员）。
 */
public class ForceNoticeCreateRequest {

    private String title;

    private String content;

    /** all / clazz / user，默认 all */
    private String targetType;

    /** 定向对象 id（clazz 为班级 id，user 为用户 id） */
    private List<Long> targetIds;

    /** normal / urgent，默认 normal */
    private String level;

    /** 关联比赛 id（可选） */
    private Long contestId;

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
}
