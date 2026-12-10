package com.ojtime.web.admin.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 批量导入「确认导入」结果（阶段37）。
 */
@Data
public class UserImportResultVO {

    /** 实际新增用户数。 */
    private int inserted;

    /** 跳过（用户名已存在，幂等）数。 */
    private int skipped;

    /** 失败清单（逐条原因）。 */
    private List<UserImportRowErrorVO> failed = new ArrayList<>();

    /** 使用默认密码（123456）的新增用户数。 */
    private int defaultPasswordUsed;

    /** 非致命警告（如角色名不存在、内置学生角色缺失等），不影响导入。 */
    private List<String> warnings = new ArrayList<>();

    /** 默认密码提示（供前端展示）。 */
    private String defaultPassword = "123456";
}
