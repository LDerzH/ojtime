package com.ojtime.web.admin.dto;

import lombok.Data;

import java.util.List;

/**
 * 批量导入确认请求（阶段37）。
 *
 * <p>两种用法（择一）：</p>
 * <ul>
 *   <li>{@code rows}：把预览得到的 {@code valid} 行原样回传（推荐，避免二次解析差异）；</li>
 *   <li>{@code csv}：重新上传同一份 CSV 文本（后端以「当前库状态」重新校验）。</li>
 * </ul>
 */
@Data
public class UserImportConfirmRequest {

    private List<UserImportRowVO> rows;

    private String csv;
}
