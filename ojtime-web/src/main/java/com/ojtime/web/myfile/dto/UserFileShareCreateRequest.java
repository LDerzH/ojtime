package com.ojtime.web.myfile.dto;

import lombok.Data;

/** 生成分享链接请求体（136）。{@code expireDays} 缺省 7；0 = 永久。 */
@Data
public class UserFileShareCreateRequest {

    /** 有效天数：默认 7；0 表示永久。 */
    private Integer expireDays;
}
