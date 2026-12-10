package com.ojtime.web.taglib.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/** 标签库导入结果（校验通过才写库）。 */
@Data
public class TagImportResult {

    /** 是否导入成功（false 时 errors 必非空、未写库）。 */
    private boolean ok;
    /** 标签总数（导入文件声明/实际）。 */
    private int total;
    /** 别名总数。 */
    private int aliasTotal;
    /** 新增数。 */
    private int inserted;
    /** 更新数。 */
    private int updated;
    /** 校验或执行错误。 */
    private List<String> errors = new ArrayList<>();
}
