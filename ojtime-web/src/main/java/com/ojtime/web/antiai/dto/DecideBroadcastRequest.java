package com.ojtime.web.antiai.dto;

/** 班主任确认全班通报的请求体。 */
public class DecideBroadcastRequest {

    /** true = 通报全班；false = 不通报 */
    private Boolean broadcast;

    /** 仅 broadcast=true 时有效：true = 点名（显示学生账号）；false = 不点名 */
    private Boolean showName;

    public Boolean getBroadcast() {
        return broadcast;
    }

    public void setBroadcast(Boolean broadcast) {
        this.broadcast = broadcast;
    }

    public Boolean getShowName() {
        return showName;
    }

    public void setShowName(Boolean showName) {
        this.showName = showName;
    }
}
