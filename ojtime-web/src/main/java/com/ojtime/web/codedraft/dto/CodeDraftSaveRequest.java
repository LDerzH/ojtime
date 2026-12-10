package com.ojtime.web.codedraft.dto;

/** 保存代码草稿请求体。 */
public class CodeDraftSaveRequest {

    private String language = "cpp";

    private String code;

    public String getLanguage() {
        return language;
    }

    public void setLanguage(String language) {
        this.language = language;
    }

    public String getCode() {
        return code;
    }

    public void setCode(String code) {
        this.code = code;
    }
}
