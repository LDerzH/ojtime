package com.ojtime.web.admin;

import com.ojtime.web.admin.dto.UserImportConfirmRequest;
import com.ojtime.web.admin.dto.UserImportPreviewVO;
import com.ojtime.web.admin.dto.UserImportResultVO;
import com.ojtime.web.common.ApiResult;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;

/**
 * 批量导入用户接口（阶段37）。
 *
 * <p>挂在 {@code /api/admin/users/import} 下，权限点 {@link com.ojtime.web.auth.perm.PermKeys#USER_MANAGE}
 * （校验在 service 层，非管理员 → 403）。</p>
 *
 * <ul>
 *   <li>{@code POST /preview} —— 上传文件（multipart 字段 {@code file}，支持 CSV / xlsx）或 JSON {@code {csv}}，返回逐行校验结果，<b>不写库</b>；</li>
 *   <li>{@code POST ""} —— 确认导入（multipart 文件 / JSON {@code {rows}} 或 {@code {csv}}）；</li>
 *   <li>{@code GET /template} —— 下载 Excel(.xlsx) 模板（带框线 / 表头样式 / 填写说明）。</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/admin/users/import")
public class AdminUserImportController {

    private final UserImportService userImportService;

    public AdminUserImportController(UserImportService userImportService) {
        this.userImportService = userImportService;
    }

    // ---------------- 预览 ----------------

    /** multipart 上传预览（支持 CSV 与 xlsx，按内容嗅探）。 */
    @PostMapping(value = "/preview", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResult<UserImportPreviewVO> previewMultipart(@RequestParam("file") MultipartFile file) {
        com.ojtime.web.auth.perm.PermissionService.require(com.ojtime.web.auth.perm.PermKeys.USER_MANAGE);
        return ApiResult.ok(userImportService.previewBytes(readFile(file)));
    }

    /** JSON 文本预览：{@code {"csv": "..."}}。 */
    @PostMapping(value = "/preview", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ApiResult<UserImportPreviewVO> previewJson(@RequestBody UserImportConfirmRequest req) {
        com.ojtime.web.auth.perm.PermissionService.require(com.ojtime.web.auth.perm.PermKeys.USER_MANAGE);
        return ApiResult.ok(userImportService.preview(req == null ? null : req.getCsv()));
    }

    // ---------------- 确认导入 ----------------

    /** 重新上传文件确认导入（支持 CSV 与 xlsx，按内容嗅探）。 */
    @PostMapping(value = "", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResult<UserImportResultVO> importMultipart(@RequestParam("file") MultipartFile file) {
        com.ojtime.web.auth.perm.PermissionService.require(com.ojtime.web.auth.perm.PermKeys.USER_MANAGE);
        return ApiResult.ok(userImportService.importBytes(readFile(file)));
    }

    /**
     * JSON 确认导入：优先用 {@code rows}（预览通过的行原样回传）；无则用 {@code csv} 重新解析。
     */
    @PostMapping(value = "", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ApiResult<UserImportResultVO> importJson(@RequestBody UserImportConfirmRequest req) {
        com.ojtime.web.auth.perm.PermissionService.require(com.ojtime.web.auth.perm.PermKeys.USER_MANAGE);
        if (req == null) {
            throw new IllegalArgumentException("请求体不能为空");
        }
        if (req.getRows() != null && !req.getRows().isEmpty()) {
            return ApiResult.ok(userImportService.importRows(req.getRows()));
        }
        return ApiResult.ok(userImportService.importCsv(req.getCsv()));
    }

    // ---------------- 模板 ----------------

    /** 下载 Excel(.xlsx) 模板（带框线 / 表头样式 / 列宽 + 填写说明）。 */
    @GetMapping("/template")
    public ResponseEntity<byte[]> template() {
        byte[] body = userImportService.templateXlsxBytes();
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(new MediaType("application",
                "vnd.openxmlformats-officedocument.spreadsheetml.sheet"));
        headers.setContentDisposition(ContentDisposition.attachment()
                .filename("用户导入模板.xlsx", StandardCharsets.UTF_8)
                .build());
        headers.setContentLength(body.length);
        return new ResponseEntity<>(body, headers, org.springframework.http.HttpStatus.OK);
    }

    // ---------------- 工具 ----------------

    private static byte[] readFile(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("请上传 CSV 或 Excel(.xlsx) 文件");
        }
        try {
            return file.getBytes();
        } catch (Exception e) {
            throw new IllegalArgumentException("读取上传文件失败: " + e.getMessage());
        }
    }
}
