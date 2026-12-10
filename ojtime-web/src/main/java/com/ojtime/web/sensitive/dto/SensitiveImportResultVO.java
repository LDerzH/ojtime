package com.ojtime.web.sensitive.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 敏感词导入结果（JSON 导入 / CSV 文件导入 共用）。
 *
 * <p>CSV 文件导入（{@code POST /words/import-file}）额外填充 {@code mode/updated/removed/errors}；
 * 旧 JSON 导入接口保持兼容（这些字段为默认值）。</p>
 */
@Data
public class SensitiveImportResultVO {

    /** 导入模式：merge=合并（默认，追加 / 同词同级别更新）/ replace=覆盖（先清空再导入） */
    private String mode = "merge";

    /** 本次成功新增条数 */
    private int inserted;

    /** 本次更新条数（merge：同词同级别更新 enabled/remark） */
    private int updated;

    /** 覆盖模式清除的旧词条数（merge 恒为 0） */
    private int removed;

    /** 跳过条数（空 / 超长 / 级别非法 / 文件内重复 / 库内重复） */
    private int skipped;

    /** 库内总数 */
    private long total;

    /** 跳过的词（最多保留 100 个，避免响应过大） */
    private List<String> skippedWords = new ArrayList<>();

    /** 解析 / 校验错误说明（行号 + 原因，最多 50 条；正文不含敏感词本体以外的内容） */
    private List<String> errors = new ArrayList<>();
}
