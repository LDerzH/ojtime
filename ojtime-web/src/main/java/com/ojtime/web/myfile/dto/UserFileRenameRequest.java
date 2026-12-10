package com.ojtime.web.myfile.dto;

import lombok.Data;

/**
 * 重命名请求（136）：仅修改展示用文件名。
 */
@Data
public class UserFileRenameRequest {

    /** 新文件名（会经 {@code UserFileValidator.sanitizeFileName} 清洗与校验） */
    private String fileName;
}
