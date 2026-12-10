package com.ojtime.web.sensitive;

import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.common.ApiResult;
import com.ojtime.web.sensitive.dto.OcrTestResultVO;
import com.ojtime.web.sensitive.dto.SensitiveAllowWordPageVO;
import com.ojtime.web.sensitive.dto.SensitiveAllowWordRequest;
import com.ojtime.web.sensitive.dto.SensitiveAllowWordVO;
import com.ojtime.web.sensitive.dto.SensitiveHitPageVO;
import com.ojtime.web.sensitive.dto.SensitiveImportRequest;
import com.ojtime.web.sensitive.dto.SensitiveImportResultVO;
import com.ojtime.web.sensitive.dto.SensitiveStatsVO;
import com.ojtime.web.sensitive.dto.SensitiveWordLogPageVO;
import com.ojtime.web.sensitive.dto.SensitiveWordPageVO;
import com.ojtime.web.sensitive.dto.SensitiveWordRequest;
import com.ojtime.web.sensitive.dto.SensitiveWordStatsVO;
import com.ojtime.web.sensitive.dto.SensitiveWordVO;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.Map;

/**
 * 敏感词管理接口（阶段「敏感词过滤 + 自动禁言」）。
 *
 * <p>挂 {@code /api/admin/**} 下：URL 级闸门 = 已登录 + 任意管理类权限点；
 * 各方法内部再校验管理员专属权限点 {@link PermKeys#SENSITIVE_MANAGE}（{@code system.sensitive}）。</p>
 */
@RestController
@RequestMapping("/api/admin/sensitive")
public class AdminSensitiveController {

    private final SensitiveWordService wordService;
    private final SensitiveSettings settings;
    private final SensitiveOcrService ocrService;

    public AdminSensitiveController(SensitiveWordService wordService, SensitiveSettings settings,
                                    SensitiveOcrService ocrService) {
        this.wordService = wordService;
        this.settings = settings;
        this.ocrService = ocrService;
    }

    // ---------------- 词库 ----------------

    /** GET /api/admin/sensitive/words 词库分页（keyword / level / enabled）。 */
    @GetMapping("/words")
    public ApiResult<SensitiveWordPageVO> list(@RequestParam(required = false) String keyword,
                                               @RequestParam(required = false) Integer level,
                                               @RequestParam(required = false) String category,
                                               @RequestParam(required = false) Boolean enabled,
                                               @RequestParam(defaultValue = "1") long page,
                                               @RequestParam(defaultValue = "20") long size) {
        return ApiResult.ok(wordService.list(keyword, level, enabled, category, page, size));
    }

    /** POST /api/admin/sensitive/words 新增词条。 */
    @PostMapping("/words")
    public ApiResult<SensitiveWordVO> create(@RequestBody SensitiveWordRequest req) {
        return ApiResult.ok(wordService.create(req));
    }

    /** PUT /api/admin/sensitive/words/{id} 编辑词条。 */
    @PutMapping("/words/{id}")
    public ApiResult<SensitiveWordVO> update(@PathVariable Long id, @RequestBody SensitiveWordRequest req) {
        return ApiResult.ok(wordService.update(id, req));
    }

    /** DELETE /api/admin/sensitive/words/{id} 删除词条。 */
    @DeleteMapping("/words/{id}")
    public ApiResult<Void> delete(@PathVariable Long id) {
        wordService.delete(id);
        return ApiResult.ok(null);
    }

    /** POST /api/admin/sensitive/words/import 批量导入。 */
    @PostMapping("/words/import")
    public ApiResult<SensitiveImportResultVO> importWords(@RequestBody SensitiveImportRequest req) {
        return ApiResult.ok(wordService.importWords(req));
    }

    /** GET /api/admin/sensitive/words/export 导出当前词库（CSV）。 */
    @GetMapping("/words/export")
    public ResponseEntity<byte[]> exportWords() {
        byte[] body = wordService.exportCsv();
        String filename = "sensitive-words-" + java.time.LocalDate.now() + ".csv";
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + filename + "\"")
                .contentType(MediaType.parseMediaType("text/csv; charset=UTF-8"))
                .body(body);
    }

    /** GET /api/admin/sensitive/words/stats 词库规模统计（轻量概览，不返回词条）。 */
    @GetMapping("/words/stats")
    public ApiResult<SensitiveWordStatsVO> wordStats() {
        return ApiResult.ok(wordService.wordStats());
    }

    /**
     * POST /api/admin/sensitive/words/import-file 上传 CSV 导入（与导出同格式）。
     *
     * <p>multipart：{@code file}=CSV（列 word,level,enabled,remark），{@code mode}=merge|replace。</p>
     */
    @PostMapping("/words/import-file")
    public ApiResult<SensitiveImportResultVO> importFile(@RequestParam("file") MultipartFile file,
                                                         @RequestParam(defaultValue = "merge") String mode) {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("请上传 CSV 文件");
        }
        if (file.getSize() > 2L * 1024 * 1024) {
            throw new IllegalArgumentException("CSV 文件过大（上限 2MB）");
        }
        String content;
        try {
            byte[] bytes = file.getBytes();
            content = new String(bytes, java.nio.charset.StandardCharsets.UTF_8);
            // 兼容 Windows / Excel 导出的 GBK(ANSI)：UTF-8 解码出现替换符时回退 GBK
            if (content.indexOf('\uFFFD') >= 0) {
                content = new String(bytes, java.nio.charset.Charset.forName("GBK"));
            }
        } catch (java.io.IOException e) {
            throw new IllegalArgumentException("读取上传文件失败：" + e.getMessage());
        }
        return ApiResult.ok(wordService.importCsv(content, mode));
    }

    /** GET /api/admin/sensitive/word-logs 改动留档分页。 */
    @GetMapping("/word-logs")
    public ApiResult<SensitiveWordLogPageVO> wordLogs(@RequestParam(required = false) String action,
                                                      @RequestParam(defaultValue = "1") long page,
                                                      @RequestParam(defaultValue = "20") long size) {
        return ApiResult.ok(wordService.listLogs(action, page, size));
    }

    // ---------------- 命中日志 ----------------

    /**
     * GET /api/admin/sensitive/hits 命中日志分页（userId / action / level / source / word）。
     *
     * <p>信息架构重构二期：新增 {@code word} 精确匹配过滤，支撑「规则 → 命中记录」跳转
     * （命中日志只存命中词原文、不存词条 id，故按词文本精确匹配）。</p>
     */
    @GetMapping("/hits")
    public ApiResult<SensitiveHitPageVO> hits(@RequestParam(required = false) Long userId,
                                              @RequestParam(required = false) String action,
                                              @RequestParam(required = false) Integer level,
                                              @RequestParam(required = false) String source,
                                              @RequestParam(required = false) String word,
                                              @RequestParam(defaultValue = "1") long page,
                                              @RequestParam(defaultValue = "20") long size) {
        return ApiResult.ok(wordService.hits(userId, action, level, source, word, page, size));
    }

    // ---------------- 豁免词 ----------------

    /** GET /api/admin/sensitive/allow-words 豁免词分页。 */
    @GetMapping("/allow-words")
    public ApiResult<SensitiveAllowWordPageVO> listAllowWords(@RequestParam(required = false) String keyword,
                                                             @RequestParam(defaultValue = "1") long page,
                                                             @RequestParam(defaultValue = "20") long size) {
        return ApiResult.ok(wordService.listAllowWords(keyword, page, size));
    }

    /** POST /api/admin/sensitive/allow-words 新增豁免词。 */
    @PostMapping("/allow-words")
    public ApiResult<SensitiveAllowWordVO> createAllowWord(@RequestBody SensitiveAllowWordRequest req) {
        return ApiResult.ok(wordService.createAllowWord(req));
    }

    /** DELETE /api/admin/sensitive/allow-words/{id} 删除豁免词。 */
    @DeleteMapping("/allow-words/{id}")
    public ApiResult<Void> deleteAllowWord(@PathVariable Long id) {
        wordService.deleteAllowWord(id);
        return ApiResult.ok(null);
    }

    // ---------------- 统计（误杀监控） ----------------

    /** GET /api/admin/sensitive/stats 命中统计（Top 词 / Top 用户 / 按天趋势 / 级别分布）。 */
    @GetMapping("/stats")
    public ApiResult<SensitiveStatsVO> stats(@RequestParam(defaultValue = "7") int days) {
        return ApiResult.ok(wordService.stats(days));
    }

    // ---------------- 策略配置 ----------------

    /** GET /api/admin/sensitive/settings 读取策略配置。 */
    @GetMapping("/settings")
    public ApiResult<Map<String, String>> getSettings() {
        PermissionService.require(PermKeys.SENSITIVE_MANAGE, "无权限查看敏感词策略");
        return ApiResult.ok(settings.readAll());
    }

    /** PUT /api/admin/sensitive/settings 保存策略配置。 */
    @PutMapping("/settings")
    public ApiResult<Map<String, String>> updateSettings(@RequestBody Map<String, String> updates) {
        return ApiResult.ok(settings.update(updates));
    }

    // ---------------- 图片审核（OCR）配置 ----------------

    /** GET /api/admin/sensitive/ocr/settings 读取图片审核配置（apiKey 打码）。 */
    @GetMapping("/ocr/settings")
    public ApiResult<Map<String, String>> getOcrSettings() {
        PermissionService.require(PermKeys.SENSITIVE_MANAGE, "无权限查看图片审核配置");
        return ApiResult.ok(settings.readOcr());
    }

    /** PUT /api/admin/sensitive/ocr/settings 保存图片审核配置（apiKey 留空/打码=不修改）。 */
    @PutMapping("/ocr/settings")
    public ApiResult<Map<String, String>> updateOcrSettings(@RequestBody Map<String, String> updates) {
        return ApiResult.ok(settings.updateOcr(updates));
    }

    /** POST /api/admin/sensitive/ocr/test 用当前（或页面覆盖的）配置试调一张小图，验证 key/模型。 */
    @PostMapping("/ocr/test")
    public ApiResult<OcrTestResultVO> testOcr(@RequestBody(required = false) Map<String, String> overrides) {
        return ApiResult.ok(ocrService.testConnection(overrides));
    }
}
