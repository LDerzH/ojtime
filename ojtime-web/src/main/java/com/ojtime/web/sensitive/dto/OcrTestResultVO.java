package com.ojtime.web.sensitive.dto;

import lombok.Data;

/**
 * 图片审核「测试连接」结果（管理端按钮）。
 *
 * <p>不含任何密钥信息；失败时 {@code message} 仅回显上游错误码。</p>
 */
@Data
public class OcrTestResultVO {

    /** 是否连通并成功取得响应 */
    private boolean ok;

    /** 耗时（毫秒） */
    private long elapsedMs;

    /** 使用的模型名 */
    private String model;

    /** 人读结果描述（成功 / 失败原因，已脱敏） */
    private String message;
}
