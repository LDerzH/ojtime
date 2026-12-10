package com.ojtime.web.admin.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 批量导入「预览」结果（阶段37，不写库）。
 */
@Data
public class UserImportPreviewVO {

    /** 数据行总数（不含表头；已被忽略的空行/注释行不计）。 */
    private int total;

    /** 校验通过、可导入的行。 */
    private List<UserImportRowVO> valid = new ArrayList<>();

    /** 不合法（用户名缺失 / 格式非法 / 超长等）的行。 */
    private List<UserImportRowErrorVO> invalid = new ArrayList<>();

    /** 与库中已有用户名冲突或同批内重复的行。 */
    private List<UserImportRowErrorVO> duplicates = new ArrayList<>();

    /** 留空密码、导入时将使用默认密码的行数。 */
    private int willGeneratePassword;

    /** 默认密码（供前端提示文案使用；始终为常量）。 */
    private String defaultPassword = "123456";

    /** 解析/表头等层面的致命错误（非空时通常整体拒绝，不进入逐行校验）。 */
    private String error;
}
