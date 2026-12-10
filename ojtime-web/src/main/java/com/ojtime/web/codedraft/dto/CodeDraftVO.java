package com.ojtime.web.codedraft.dto;

import java.time.OffsetDateTime;

/** 代码草稿视图：无草稿时 code 为空、updatedAt 为 null。 */
public class CodeDraftVO {

    private String code = "";

    private String language;

    private OffsetDateTime updatedAt;

    public String getCode() {
        return code;
    }

    public void setCode(String code) {
        this.code = code == null ? "" : code;
    }

    public String getLanguage() {
        return language;
    }

    public void setLanguage(String language) {
        this.language = language;
    }

    public OffsetDateTime getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(OffsetDateTime updatedAt) {
        this.updatedAt = updatedAt;
    }
}
