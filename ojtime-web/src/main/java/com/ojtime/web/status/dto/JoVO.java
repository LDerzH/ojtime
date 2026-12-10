package com.ojtime.web.status.dto;

import lombok.Data;

/** 评测机（jo）状态：online=空闲可用 / busy=正在判题 / offline=离线（服务不可达）。 */
@Data
public class JoVO {

    /** online | busy | offline */
    private String status;

    public JoVO() {
    }

    public JoVO(String status) {
        this.status = status;
    }
}
