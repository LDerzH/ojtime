package com.ojtime.web.teachplan;

import com.ojtime.web.admin.CsvSupport;
import com.ojtime.web.admin.XlsxSupport;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.VerticalAlignment;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 教学计划导入解析（155 Slice1）：xlsx / csv 同构，复用 {@link XlsxSupport} / {@link CsvSupport}。
 *
 * <p>只负责「文本 → 原始二维行」与「生成模板」，不写库、不做权限校验、不做标签匹配
 * （标签匹配由 {@link TeachPlanService} 完成）。</p>
 *
 * <p>列名大小写不敏感、顺序随意、支持中英文别名（与用户导入口径一致）。</p>
 */
public final class TeachPlanImportParser {

    private TeachPlanImportParser() {
    }

    /** 模板表头（中文，与解析别名一致）。 */
    private static final String[] TEMPLATE_HEADER = {
            "阶段序号", "阶段名称", "教学目标", "知识点", "难度下界", "难度上界", "建议课时", "每课题量"
    };
    private static final int[] COL_WIDTHS = {10, 30, 44, 30, 10, 10, 10, 10};

    /** 一行原始记录。 */
    public static final class RawRow {
        public final int line;
        public final String seq;
        public final String title;
        public final String objective;
        public final String tags;
        public final String diffMin;
        public final String diffMax;
        public final String lessonCount;
        public final String perLesson;

        RawRow(int line, String seq, String title, String objective, String tags,
               String diffMin, String diffMax, String lessonCount, String perLesson) {
            this.line = line;
            this.seq = seq;
            this.title = title;
            this.objective = objective;
            this.tags = tags;
            this.diffMin = diffMin;
            this.diffMax = diffMax;
            this.lessonCount = lessonCount;
            this.perLesson = perLesson;
        }
    }

    /** 解析结果：表头是否识别 + 原始行。 */
    public static final class Parsed {
        public boolean headerMatched;
        public final List<String> headerLabels = new ArrayList<>();
        public final List<RawRow> rows = new ArrayList<>();

        Parsed(boolean headerMatched) {
            this.headerMatched = headerMatched;
        }
    }

    /** 判断是否 xlsx。 */
    public static boolean isXlsx(byte[] data) {
        return XlsxSupport.isXlsx(data);
    }

    /**
     * 解析上传内容（xlsx 自动识别；否则按 UTF-8 CSV）。
     */
    public static Parsed parse(byte[] data) {
        List<CsvSupport.Record> records;
        if (XlsxSupport.isXlsx(data)) {
            records = XlsxSupport.readRecords(data);
        } else {
            records = CsvSupport.parse(new String(data == null ? new byte[0] : data, StandardCharsets.UTF_8));
        }
        Parsed out = new Parsed(false);
        if (records.isEmpty()) {
            return out;
        }
        // 表头
        CsvSupport.Record head = records.get(0);
        List<Integer> idx = new ArrayList<>();
        int n = head.cells().size();
        // 各目标列在表头中的下标（-1=未提供）
        int cSeq = -1, cTitle = -1, cObj = -1, cTags = -1, cMin = -1, cMax = -1, cLes = -1, cPer = -1;
        for (int i = 0; i < n; i++) {
            String raw = head.cells().get(i);
            out.headerLabels.add(raw);
            String key = norm(raw);
            if (cSeq < 0 && in(key, "阶段序号", "序号", "seq", "阶段", "顺序")) {
                cSeq = i;
            } else if (cTitle < 0 && in(key, "阶段名称", "名称", "标题", "title")) {
                cTitle = i;
            } else if (cObj < 0 && in(key, "教学目标", "目标", "教学目的", "objective")) {
                cObj = i;
            } else if (cTags < 0 && in(key, "知识点", "标签", "知识点标签", "tags", "tag")) {
                cTags = i;
            } else if (cMin < 0 && in(key, "难度下界", "难度下限", "最小难度", "难度min")) {
                cMin = i;
            } else if (cMax < 0 && in(key, "难度上界", "难度上限", "最大难度", "难度max")) {
                cMax = i;
            } else if (cLes < 0 && in(key, "建议课时", "课时", "课时数", "lessoncount")) {
                cLes = i;
            } else if (cPer < 0 && in(key, "每课题量", "题量", "每课建议题量", "problemsperlesson")) {
                cPer = i;
            }
        }
        out.headerMatched = (cSeq >= 0 || cTitle >= 0);
        if (!out.headerMatched) {
            return out;
        }
        for (int r = 1; r < records.size(); r++) {
            CsvSupport.Record rec = records.get(r);
            out.rows.add(new RawRow(rec.line(),
                    get(rec, cSeq), get(rec, cTitle), get(rec, cObj), get(rec, cTags),
                    get(rec, cMin), get(rec, cMax), get(rec, cLes), get(rec, cPer)));
        }
        return out;
    }

    private static String get(CsvSupport.Record rec, int idx) {
        if (idx < 0 || idx >= rec.cells().size()) {
            return "";
        }
        String v = rec.cells().get(idx);
        return v == null ? "" : v.trim();
    }

    private static boolean in(String key, String... names) {
        for (String nm : names) {
            if (norm(nm).equals(key)) {
                return true;
            }
        }
        return false;
    }

    /** 归一化列名：去空白、去常见全/半角标点、转小写。 */
    private static String norm(String s) {
        if (s == null) {
            return "";
        }
        String t = s.replaceAll("[\\s\\u3000]", "").toLowerCase(Locale.ROOT);
        t = t.replace("（", "(").replace("）", ")").replace("：", ":").replace("、", ",");
        return t;
    }

    /** 生成导入模板（xlsx）：表头 + 2 行示例 + 说明页。 */
    public static byte[] template() {
        try (Workbook wb = new XSSFWorkbook();
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            CellStyle headerStyle = headerStyle(wb);
            Sheet s1 = wb.createSheet("教学计划");
            Row header = s1.createRow(0);
            for (int i = 0; i < TEMPLATE_HEADER.length; i++) {
                Cell c = header.createCell(i);
                c.setCellValue(TEMPLATE_HEADER[i]);
                c.setCellStyle(headerStyle);
                s1.setColumnWidth(i, COL_WIDTHS[i] * 256);
            }
            Object[][] demo = {
                    {1, "第 1 阶段 · 入门与顺序结构", "掌握变量、输入输出、顺序与分支", "顺序结构,分支", 1, 3, 2, 2},
                    {2, "第 2 阶段 · 循环与数组", "掌握 for/while 循环与一维数组", "循环,数组", 2, 5, 3, 2},
            };
            for (int r = 0; r < demo.length; r++) {
                Row row = s1.createRow(1 + r);
                for (int c = 0; c < demo[r].length; c++) {
                    Cell cell = row.createCell(c);
                    Object v = demo[r][c];
                    if (v instanceof Number num) {
                        cell.setCellValue(num.doubleValue());
                    } else {
                        cell.setCellValue(String.valueOf(v));
                    }
                }
            }
            s1.createFreezePane(0, 1);

            Sheet s2 = wb.createSheet("填写说明");
            s2.setColumnWidth(0, 110 * 256);
            String[] notes = {
                    "教学计划导入模板 · 填写说明",
                    "",
                    "1. 在「教学计划」工作表按表头逐行填写，每行一个阶段。",
                    "2. 阶段序号：必填，1,2,3…（决定阶段顺序）。",
                    "3. 阶段名称：必填。",
                    "4. 教学目标：建议填写，供 AI 选题与教师参考。",
                    "5. 知识点：可选，多个用逗号/顿号分隔（如：循环,数组）；匹配不到站内标签时给出提示，不阻断导入。",
                    "6. 难度下界 / 难度上界：可选，1-10。",
                    "7. 建议课时 / 每课题量：可选，默认 1 / 2。",
                    "8. 另存为 CSV 也支持上传（UTF-8）。",
                    "9. 建议先「预览校验」确认无误后再落库。",
            };
            CellStyle noteStyle = wb.createCellStyle();
            noteStyle.setVerticalAlignment(VerticalAlignment.CENTER);
            for (int i = 0; i < notes.length; i++) {
                Row r = s2.createRow(i);
                Cell c = r.createCell(0);
                c.setCellValue(notes[i]);
                c.setCellStyle(noteStyle);
            }
            wb.write(out);
            return out.toByteArray();
        } catch (Exception e) {
            throw new IllegalStateException("生成教学计划导入模板失败: " + e.getMessage(), e);
        }
    }

    /**
     * 生成导出工作簿（157 Slice3）：与导入模板同结构（表头 + 数据行），
     * 可被 {@link #parse(byte[])} 原样解析回来（往返一致）。
     *
     * @param rows 每行 8 列（阶段序号/阶段名称/教学目标/知识点/难度下界/难度上界/建议课时/每课题量），
     *             单元格可为 {@link Number} / {@link String} / null。
     */
    public static byte[] export(List<Object[]> rows) {
        try (Workbook wb = new XSSFWorkbook();
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            CellStyle headerStyle = headerStyle(wb);
            Sheet s1 = wb.createSheet("教学计划");
            Row header = s1.createRow(0);
            for (int i = 0; i < TEMPLATE_HEADER.length; i++) {
                Cell c = header.createCell(i);
                c.setCellValue(TEMPLATE_HEADER[i]);
                c.setCellStyle(headerStyle);
                s1.setColumnWidth(i, COL_WIDTHS[i] * 256);
            }
            int r = 1;
            if (rows != null) {
                for (Object[] row : rows) {
                    if (row == null) {
                        continue;
                    }
                    Row tr = s1.createRow(r++);
                    for (int c = 0; c < row.length && c < TEMPLATE_HEADER.length; c++) {
                        Cell cell = tr.createCell(c);
                        Object v = row[c];
                        if (v == null) {
                            cell.setBlank();
                        } else if (v instanceof Number num) {
                            cell.setCellValue(num.doubleValue());
                        } else {
                            cell.setCellValue(String.valueOf(v));
                        }
                    }
                }
            }
            s1.createFreezePane(0, 1);
            wb.write(out);
            return out.toByteArray();
        } catch (Exception e) {
            throw new IllegalStateException("导出教学计划失败: " + e.getMessage(), e);
        }
    }

    private static CellStyle headerStyle(Workbook wb) {
        CellStyle st = wb.createCellStyle();
        Font f = wb.createFont();
        f.setBold(true);
        st.setFont(f);
        return st;
    }

    /** 供调试：模板表头。 */
    public static List<String> templateHeader() {
        List<String> out = new ArrayList<>();
        for (String h : TEMPLATE_HEADER) {
            out.add(h);
        }
        return out;
    }

    /** 备用：把 map 便于测试（当前未用）。 */
    static Map<String, String> emptyMap() {
        return new HashMap<>();
    }
}
