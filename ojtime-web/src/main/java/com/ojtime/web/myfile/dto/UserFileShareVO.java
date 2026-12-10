package com.ojtime.web.myfile.dto;

import lombok.Data;

import java.time.OffsetDateTime;

/** 分享链接（创建返回 / 列表行，136）。{@code url} 形如 {@code /s/{token}}。 */
@Data
public class UserFileShareVO {

    private Long id;
    private String token;
    /** 相对站点根的分享地址：/s/{token} */
    private String url;
    /** 过期时间（null = 永久） */
    private OffsetDateTime expireAt;
    private Long downloadCount;
    private OffsetDateTime lastDownloadAt;
    private Boolean revoked;
    private OffsetDateTime createdAt;
    /** 是否仍在有效期内且未撤销 */
    private Boolean active;
}
