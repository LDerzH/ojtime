package com.ojtime.web.admin;

import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 批量导入用户「解析」（自 {@link UserImportService} 抽出）：CSV / xlsx 按内容嗅探解析为
 * 统一的 {@link RawRow} 记录（表头映射、注释行过滤、行数上限），<b>不做校验、不写库</b>。
 *
 * <p>校验与落库由 {@link UserImportImporter} 负责，门面 {@link UserImportService} 负责编排。
 * 对外行为与抽出前一致。</p>
 *
 * <p>每行 6 列（阶段50）：{@code username,email,password,realname,grade,clazz}。
 * {@code username}/{@code email} 必填；{@code password/realname/grade/clazz} 选填。
 * 兼容旧 5 列文件（缺 {@code grade}/{@code clazz} 列时视为空）。</p>
 */
@Service
public class UserImportParser {

    /** 单次导入行数上限（防超大文件打爆库）。 */
    public static final int MAX_ROWS = 5000;

    /**
     * 按内容嗅探解析：xlsx（zip 魔数 PK）→ POI 读第一个 sheet；否则按 UTF-8 CSV。
     */
    public Parsed parseAny(byte[] data) {
        Parsed p = new Parsed();
        if (data == null || data.length == 0) {
            p.error = "文件内容为空";
            return p;
        }
        if (XlsxSupport.isXlsx(data)) {
            try {
                return parseRecords(XlsxSupport.readRecords(data));
            } catch (Exception e) {
                p.error = "Excel 解析失败: " + e.getMessage();
                return p;
            }
        }
        return parseCsv(new String(data, StandardCharsets.UTF_8));
    }

    /** 解析 UTF-8 CSV 文本。 */
    public Parsed parseCsv(String csv) {
        Parsed p = new Parsed();
        if (csv == null || csv.trim().isEmpty()) {
            p.error = "CSV 内容为空";
            return p;
        }
        return parseRecords(CsvSupport.parse(csv));
    }

    /**
     * 由「表头 + 数据行」记录统一构建 {@link RawRow}（CSV 与 xlsx 共用）。
     * 过滤注释行（首字段以 # 开头）、按列名映射（大小写不敏感、顺序随意）。
     */
    private Parsed parseRecords(List<CsvSupport.Record> records) {
        Parsed p = new Parsed();
        if (records == null || records.isEmpty()) {
            p.error = "文件无有效内容";
            return p;
        }
        // 过滤注释行（首字段以 # 开头）
        List<CsvSupport.Record> data = new ArrayList<>();
        for (CsvSupport.Record r : records) {
            List<String> cells = r.cells();
            String first = cells.isEmpty() ? "" : cells.get(0).trim();
            if (first.startsWith("#")) {
                continue;
            }
            data.add(r);
        }
        if (data.isEmpty()) {
            p.error = "文件无有效内容（仅表头或全为注释）";
            return p;
        }
        if (data.size() > MAX_ROWS + 1) {
            p.error = "单次导入行数超过上限 " + MAX_ROWS;
            return p;
        }
        // 表头
        CsvSupport.Record header = data.get(0);
        Map<String, Integer> col = new LinkedHashMap<>();
        for (int i = 0; i < header.cells().size(); i++) {
            String name = header.cells().get(i).trim().toLowerCase(Locale.ROOT);
            if (!name.isEmpty()) {
                col.putIfAbsent(name, i);
            }
        }
        if (!col.containsKey("username")) {
            p.error = "缺少必需的表头列 username";
            return p;
        }
        for (int k = 1; k < data.size(); k++) {
            CsvSupport.Record rec = data.get(k);
            RawRow rr = new RawRow();
            rr.row = rec.line();
            rr.username = cell(rec.cells(), col.get("username"));
            rr.realname = cell(rec.cells(), col.get("realname"));
            rr.email = cell(rec.cells(), col.get("email"));
            rr.password = cell(rec.cells(), col.get("password"));
            rr.grade = cell(rec.cells(), col.get("grade"));
            // 班级列：主列名 clazz，兼容别名 class（阶段50）
            Integer clazzIdx = col.containsKey("clazz") ? col.get("clazz") : col.get("class");
            rr.clazz = cell(rec.cells(), clazzIdx);
            Integer cultureClassIdx = col.get("culture_class");
            if (cultureClassIdx == null) cultureClassIdx = col.get("cultureclass");
            if (cultureClassIdx == null) cultureClassIdx = col.get("文化课班级");
            if (cultureClassIdx == null) cultureClassIdx = col.get("行政班");
            rr.cultureClass = cell(rec.cells(), cultureClassIdx);
            // 校区列（多校区改造 R6）：列名 campus 或 校区，按名称匹配校区；空 = 不指定
            Integer campusIdx = col.containsKey("campus") ? col.get("campus") : col.get("校区");
            rr.campus = cell(rec.cells(), campusIdx);
            // 旧列 school 已弃用：即使 CSV 里出现也不解析（静默忽略，不报错）
            // 已废弃列 permission / roles：同样不解析、不校验（出现即忽略，不报错）
            p.rows.add(rr);
        }
        return p;
    }

    private static String cell(List<String> cells, Integer idx) {
        if (idx == null || idx < 0 || idx >= cells.size()) {
            return "";
        }
        String v = cells.get(idx);
        return v == null ? "" : v;
    }

    // ==================================================================
    // 内部数据结构
    // ==================================================================

    /** 解析后的一行原始数据（未校验）。 */
    static final class RawRow {
        int row;
        String username;
        String realname;
        String email;
        String password;
        String grade;
        /** 班级名（阶段50；可选，用于匹配教学班）。 */
        String clazz;
        /** 文化课班级（可选，自由文本，≤32 字）。 */
        String cultureClass;
        /** 校区名（多校区改造 R6；可选，用于匹配校区）。 */
        String campus;
        String school;
    }

    /** 解析结果：error 非空表示解析失败，否则 rows 为有效数据行。 */
    static final class Parsed {
        String error;
        List<RawRow> rows = new ArrayList<>();
    }
}
