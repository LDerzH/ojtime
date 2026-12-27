package com.ojtime.web.admin;

import com.ojtime.web.admin.dto.UserImportPreviewVO;
import com.ojtime.web.admin.dto.UserImportResultVO;
import com.ojtime.web.admin.dto.UserImportRowVO;
import com.ojtime.web.audit.Audit;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.realname.RealnameService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * 批量导入用户服务（阶段37）：<b>门面（facade）</b>。
 *
 * <p><b>两段式流程</b>：</p>
 * <ol>
 *   <li>{@link #preview(String)} 解析 + 逐行校验（<b>不写库</b>）；</li>
 *   <li>{@link #importCsv(String)} / {@link #importRows(List)} 只导入校验通过的行。</li>
 * </ol>
 *
 * <p><b>CSV 列</b>（阶段50 起）：{@code username,email,password,realname,grade,clazz,campus}。</p>
 * <ul>
 *   <li>{@code username} —— <b>必填</b>（规则同注册：3~32 位字母 / 数字 / 下划线）；</li>
 *   <li>{@code email} —— <b>必填</b>（与注册完全一致：格式校验 + 唯一，<b>大小写不敏感</b>；落库 trim + 小写）；</li>
 *   <li>{@code password} —— 选填（留空 → 默认密码 {@value #DEFAULT_PASSWORD}）；</li>
 *   <li>{@code realname} / {@code grade} / {@code clazz} —— 选填（年级 / 班级名能匹配字典则写入并关联）。</li>
 * </ul>
 * <p>兼容：旧列名 {@code school} 若出现则<b>忽略</b>（不报错）；列名大小写不敏感、顺序随意；
 * 旧 5 列文件（缺 {@code grade}/{@code clazz}）仍可正常导入（视为空）。</p>
 *
 * <p><b>已废弃列</b>：{@code permission} / {@code roles} 两个可选列自本阶段起<b>不再识别</b>——
 * 即使 CSV 中出现也一律忽略，既不参与校验、也不影响导入结果（导入用户 {@code permission} 恒为 0，
 * 初始角色与实名状态统一由 {@link RealnameService} 按实名信息决定）。模板中亦不再列出这两列。</p>
 *
 * <p><b>拆分类</b>：CSV / xlsx → 原始行由 {@link UserImportParser} 负责，
 * 校验与落库由 {@link UserImportImporter} 负责；本类仅保留权限校验、编排与模板生成，
 * 所有公有方法签名一字不变，供既有调用方（AdminUserController 等）零改动使用。</p>
 */
@Service
public class UserImportService {

    /** 留空密码时的默认密码。 */
    public static final String DEFAULT_PASSWORD = "123456";

    private final UserImportParser parser;
    private final UserImportImporter importer;

    public UserImportService(UserImportParser parser, UserImportImporter importer) {
        this.parser = parser;
        this.importer = importer;
    }

    // ==================================================================
    // 预览（不写库）
    // ==================================================================

    public UserImportPreviewVO preview(String csv) {
        PermissionService.require(PermKeys.USER_MANAGE, "无权限批量导入用户");
        return previewParsed(parser.parseCsv(csv));
    }

    /**
     * 上传文件预览（阶段43）：按内容嗅探 CSV / xlsx，统一走同一套解析 + 校验。
     * <p>文件为 zip 魔数 {@code PK} → 视为 xlsx；否则按 UTF-8 CSV 处理。</p>
     */
    public UserImportPreviewVO previewBytes(byte[] data) {
        PermissionService.require(PermKeys.USER_MANAGE, "无权限批量导入用户");
        return previewParsed(parser.parseAny(data));
    }

    private UserImportPreviewVO previewParsed(UserImportParser.Parsed parsed) {
        UserImportPreviewVO vo = new UserImportPreviewVO();
        if (parsed.error != null) {
            vo.setError(parsed.error);
            return vo;
        }
        importer.validateInto(parsed.rows, vo);
        return vo;
    }

    // ==================================================================
    // 确认导入
    // ==================================================================

    @Audit(action = "user.import", targetType = "user")
    @Transactional
    public UserImportResultVO importCsv(String csv) {
        PermissionService.require(PermKeys.USER_MANAGE, "无权限批量导入用户");
        return importParsed(parser.parseCsv(csv));
    }

    /**
     * 上传文件确认导入（阶段43）：CSV / xlsx 均可，按内容嗅探。
     */
    @Audit(action = "user.import", targetType = "user")
    @Transactional
    public UserImportResultVO importBytes(byte[] data) {
        PermissionService.require(PermKeys.USER_MANAGE, "无权限批量导入用户");
        return importParsed(parser.parseAny(data));
    }

    private UserImportResultVO importParsed(UserImportParser.Parsed parsed) {
        if (parsed.error != null) {
            throw new IllegalArgumentException(parsed.error);
        }
        return importer.doImport(parsed.rows);
    }

    @Audit(action = "user.import", targetType = "user")
    @Transactional
    public UserImportResultVO importRows(List<UserImportRowVO> rows) {
        PermissionService.require(PermKeys.USER_MANAGE, "无权限批量导入用户");
        List<UserImportParser.RawRow> raw = new ArrayList<>();
        if (rows != null) {
            int idx = 0;
            for (UserImportRowVO r : rows) {
                if (r == null) {
                    continue;
                }
                idx++;
                UserImportParser.RawRow rr = new UserImportParser.RawRow();
                rr.row = r.getRow() == null ? idx : r.getRow();
                rr.username = r.getUsername();
                rr.realname = r.getRealname();
                rr.email = r.getEmail();
                rr.password = r.getPassword();
                rr.grade = r.getGrade();
                rr.clazz = r.getClazz();
                rr.cultureClass = r.getCultureClass();
                rr.campus = r.getCampus();
                rr.school = r.getSchool();
                // 已废弃列 permission / roles：即使请求体里带了也忽略（不再参与导入）
                raw.add(rr);
            }
        }
        return importer.doImport(raw);
    }

    /**
     * 模板文件字节（阶段43 起）：真 Excel(.xlsx)，带框线 / 表头样式 / 列宽 +
     * Sheet2 填写说明。取代原 CSV 模板（解决「Excel 打开白白一片」问题）。
     */
    public byte[] templateXlsxBytes() {
        PermissionService.require(PermKeys.USER_MANAGE, "无权限批量导入用户");
        return XlsxSupport.buildTemplate();
    }

    /** 旧 CSV 模板字节（UTF-8 + BOM）。保留以兼容旧调用，不再作为默认模板。 */
    public byte[] templateBytes() {
        PermissionService.require(PermKeys.USER_MANAGE, "无权限批量导入用户");
        // BOM + 表头 + 说明注释 + 2 行示例（# 开头，导入时自动忽略）
        String content = "\uFEFF"
                + "username,email,password,realname,grade,clazz,campus,culture_class\n"
                + "# 说明：密码留空则使用默认密码 " + DEFAULT_PASSWORD + "（建议首次登录后修改）\n"
                + "# campus 填校区名（如 河间校区）；校级账号指定年级或班级时，多校区下必须填写校区\n"
                + "# 用户名规则：3~32 位字母 / 数字 / 下划线\n"
                + "# 邮箱必填、全站唯一（大小写不敏感）；realname / grade / clazz 可选\n"
                + "# realname 非空且 grade 能匹配到年级字典 → 视为已实名；grade / clazz 需与校区一致\n"
                + "# 表头顺序随意、大小写不敏感；旧列 school 已弃用（出现会被忽略）\n"
                + "# 以下 # 开头的示例行导入时会被自动忽略，可直接删掉后填写真实数据\n"
                + "# zhangsan,zhangsan@example.com,,张三,高一,高一A班,河间校区\n"
                + "# lisi,lisi@example.com,,李四,高一,高一A班\n";
        return content.getBytes(StandardCharsets.UTF_8);
    }
}
