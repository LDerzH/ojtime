package com.ojtime.web.status.dto;

import lombok.Data;

/** 编译器条目：名称 + 版本（探测失败时 version 为 null）。 */
@Data
public class CompilerVO {

    private String name;

    /** 版本号，如 13.3.0；探测失败为 null */
    private String version;

    public CompilerVO() {
    }

    public CompilerVO(String name, String version) {
        this.name = name;
        this.version = version;
    }
}
