package com.ojtime.web.admin;

import org.apache.poi.ss.usermodel.BorderStyle;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.ClientAnchor;
import org.apache.poi.ss.usermodel.Comment;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Drawing;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.HorizontalAlignment;
import org.apache.poi.ss.usermodel.IndexedColors;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.VerticalAlignment;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.XSSFClientAnchor;
import org.apache.poi.xssf.usermodel.XSSFRichTextString;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Excel(.xlsx) 支持（阶段43）：批量导入用户的「模板生成」与「上传解析」。
 *
 * <p>背景：CSV 模板用 Excel 打开「白白一片」，看不出行列。因此模板改为真 Excel：
 * 带单元格框线、表头加粗 + 浅色底纹 + 居中、合理列宽，并附「填写说明」工作表。</p>
 *
 * <p><b>模板结构</b>：</p>
 * <ul>
 *   <li>Sheet1「用户导入」：第 1 行为表头 {@code username,email,password,realname,grade,clazz,campus}（英文列名，
 *       与解析口径一致）；第 2~3 行为 2 行示例数据；数据区全部细边框；密码列表头带批注；冻结首行。</li>
 *   <li>Sheet2「填写说明」：逐条说明填写规则（替代原 CSV 的 {@code #} 注释）。</li>
 * </ul>
 *
 * <p><b>上传解析</b>：{@link #readRecords(byte[])} 把 xlsx 第一个工作表读成与
 * {@link CsvSupport} 相同的 {@code Record} 列表（表头 + 数据行），从而复用同一套列名匹配 /
 * 校验 / 导入逻辑（校区、邮箱及默认密码规则完全一致）。</p>
 *
 * <p>无状态、纯工具类；不写库、不做权限校验（由调用方 service 负责）。</p>
 */
public final class XlsxSupport {

    /** 模板表头（英文列名，与解析口径一致；解析时大小写不敏感、顺序随意）。 */
    public static final String[] HEADER = {"username", "email", "password", "realname", "grade", "clazz", "campus", "culture_class"};

    /** 示例数据：2 行（明确提示需删除后再填真实数据）。 */
    private static final String[][] DEMO_ROWS = {
            {"zhangsan", "zhangsan@example.com", "", "张三", "高一", "高一A班", "河间校区", "高一3班"},
            {"lisi", "lisi@example.com", "", "李四", "高一", "高一A班", "河间校区", "高一5班"},
    };

    /** 列宽（字符数）：用户名 18 / 邮箱 28 / 密码 16 / 姓名 12 / 年级 10 / 班级 14 / 校区 18。 */
    private static final int[] COL_WIDTHS = {18, 28, 16, 12, 10, 14, 18, 16};

    private XlsxSupport() {
    }

    /** 判断上传内容是否为 xlsx（OOXML 为 zip 包，魔数 {@code PK}）。 */
    public static boolean isXlsx(byte[] data) {
        return data != null && data.length >= 4
                && data[0] == 'P' && data[1] == 'K'
                && (data[2] == 3 || data[2] == 5 || data[2] == 7);
    }

    // ==================================================================
    // 模板生成
    // ==================================================================

    /** 生成带样式的导入模板 xlsx 字节。 */
    public static byte[] buildTemplate() {
        try (Workbook wb = new XSSFWorkbook();
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {

            CellStyle headerStyle = headerStyle(wb);
            CellStyle bodyStyle = bodyStyle(wb);

            // ---------------- Sheet1：用户导入 ----------------
            Sheet s1 = wb.createSheet("用户导入");
            Row header = s1.createRow(0);
            for (int i = 0; i < HEADER.length; i++) {
                Cell c = header.createCell(i);
                c.setCellValue(HEADER[i]);
                c.setCellStyle(headerStyle);
                s1.setColumnWidth(i, COL_WIDTHS[i] * 256);
            }
            // 密码列表头批注：解释默认密码
            addComment(s1, header.getCell(2),
                    "密码可留空；留空则使用默认密码 123456（建议学生首次登录后修改）");

            // 2 行示例数据（带框线）
            for (int r = 0; r < DEMO_ROWS.length; r++) {
                Row row = s1.createRow(1 + r);
                for (int c = 0; c < DEMO_ROWS[r].length; c++) {
                    Cell cell = row.createCell(c);
                    cell.setCellValue(DEMO_ROWS[r][c]);
                    cell.setCellStyle(bodyStyle);
                }
            }
            s1.createFreezePane(0, 1);

            // ---------------- Sheet2：填写说明 ----------------
            Sheet s2 = wb.createSheet("填写说明");
            s2.setColumnWidth(0, 110 * 256);
            CellStyle noteStyle = wb.createCellStyle();
            noteStyle.setVerticalAlignment(VerticalAlignment.CENTER);
            String[] notes = {
                    "用户导入模板 · 填写说明",
                    "",
                    "1. 请在「用户导入」工作表按表头逐行填写，每行一个用户。",
                    "2. 表格中的 2 行示例数据（zhangsan / lisi）仅作演示，填写真实数据前请先删除。",
                    "3. 用户名 username：必填，3~32 位字母 / 数字 / 下划线。",
                    "4. 邮箱 email：必填，需符合邮箱格式，且全站唯一（大小写不敏感）。",
                    "5. 密码 password：可留空；留空则使用默认密码 123456（建议学生首次登录后修改）。",
                    "6. 真实姓名 realname：可选。",
                    "7. 年级 grade：可选，需与站点「年级字典」中的年级名一致。",
                    "8. 班级 clazz：可选，需与所填校区及年级的教学班名称一致。",
                    "9. 实名认定：realname 非空且 grade 能匹配到年级字典 → 视为已实名；clazz 能匹配则一并加入该班。",
                    "10. 校区 campus：填写校区名称。校级账号在多校区站点填写年级或班级时，需指定校区。",
                    "11. 请勿修改第 1 行表头的列名，否则无法识别（列顺序随意、大小写不敏感）。",
                    "12. 文化课班级 culture_class：可选，自由文本（≤32 字），如 高一3班。",
                    "13. 填写完成后保存为 .xlsx 直接上传即可；若另存为 CSV 也支持上传。",
            };
            for (int i = 0; i < notes.length; i++) {
                Row r = s2.createRow(i);
                Cell c = r.createCell(0);
                c.setCellValue(notes[i]);
                c.setCellStyle(noteStyle);
            }

            wb.write(out);
            return out.toByteArray();
        } catch (Exception e) {
            throw new IllegalStateException("生成 Excel 模板失败: " + e.getMessage(), e);
        }
    }

    private static CellStyle headerStyle(Workbook wb) {
        CellStyle st = wb.createCellStyle();
        Font f = wb.createFont();
        f.setBold(true);
        st.setFont(f);
        // 浅色底纹
        st.setFillForegroundColor(IndexedColors.GREY_25_PERCENT.getIndex());
        st.setFillPattern(FillPatternType.SOLID_FOREGROUND);
        st.setAlignment(HorizontalAlignment.CENTER);
        st.setVerticalAlignment(VerticalAlignment.CENTER);
        applyThinBorder(st);
        return st;
    }

    private static CellStyle bodyStyle(Workbook wb) {
        CellStyle st = wb.createCellStyle();
        st.setVerticalAlignment(VerticalAlignment.CENTER);
        st.setAlignment(HorizontalAlignment.LEFT);
        applyThinBorder(st);
        return st;
    }

    private static void applyThinBorder(CellStyle st) {
        st.setBorderTop(BorderStyle.THIN);
        st.setBorderBottom(BorderStyle.THIN);
        st.setBorderLeft(BorderStyle.THIN);
        st.setBorderRight(BorderStyle.THIN);
        st.setTopBorderColor(IndexedColors.GREY_50_PERCENT.getIndex());
        st.setBottomBorderColor(IndexedColors.GREY_50_PERCENT.getIndex());
        st.setLeftBorderColor(IndexedColors.GREY_50_PERCENT.getIndex());
        st.setRightBorderColor(IndexedColors.GREY_50_PERCENT.getIndex());
    }

    private static void addComment(Sheet sheet, Cell cell, String text) {
        try {
            Drawing<?> drawing = sheet.createDrawingPatriarch();
            ClientAnchor anchor = new XSSFClientAnchor(0, 0, 0, 0,
                    cell.getColumnIndex(), cell.getRowIndex(),
                    cell.getColumnIndex() + 3, cell.getRowIndex() + 4);
            Comment comment = drawing.createCellComment(anchor);
            comment.setString(new XSSFRichTextString(text));
            comment.setAuthor("OJTime");
            cell.setCellComment(comment);
        } catch (Exception ignored) {
            // 批注失败不影响模板可用性
        }
    }

    // ==================================================================
    // 上传解析（xlsx → CsvSupport.Record）
    // ==================================================================

    /**
     * 读取 xlsx 第一个工作表，返回与 {@link CsvSupport} 同构的记录列表。
     *
     * <ul>
     *   <li>物理行号取 Excel 行号（1 起），供预览/导入回显；</li>
     *   <li>整行空白（所有单元格皆空）会被跳过（与 CSV 行为一致）；</li>
     *   <li>单元格一律按显示文本取值（数字/日期等由 {@link DataFormatter} 格式化）。</li>
     * </ul>
     */
    public static List<CsvSupport.Record> readRecords(byte[] data) {
        if (data == null || data.length == 0) {
            return new ArrayList<>();
        }
        List<CsvSupport.Record> out = new ArrayList<>();
        try (Workbook wb = new XSSFWorkbook(new ByteArrayInputStream(data))) {
            if (wb.getNumberOfSheets() == 0) {
                return out;
            }
            Sheet sheet = wb.getSheetAt(0);
            DataFormatter fmt = new DataFormatter();
            for (int i = sheet.getFirstRowNum(); i <= sheet.getLastRowNum(); i++) {
                Row row = sheet.getRow(i);
                if (row == null) {
                    continue;
                }
                int last = row.getLastCellNum();
                if (last <= 0) {
                    continue;
                }
                List<String> cells = new ArrayList<>(last);
                boolean nonBlank = false;
                for (int c = 0; c < last; c++) {
                    Cell cell = row.getCell(c);
                    String v = cell == null ? "" : safeText(fmt, cell);
                    cells.add(v);
                    if (!v.isEmpty()) {
                        nonBlank = true;
                    }
                }
                if (!nonBlank) {
                    continue;
                }
                out.add(new CsvSupport.Record(i + 1, cells));
            }
        } catch (Exception e) {
            throw new IllegalArgumentException("Excel 解析失败: " + e.getMessage(), e);
        }
        return out;
    }

    private static String safeText(DataFormatter fmt, Cell cell) {
        String v;
        try {
            v = fmt.formatCellValue(cell);
        } catch (Exception e) {
            v = cell.toString();
        }
        if (v == null) {
            return "";
        }
        // 剥除可能出现的 BOM
        if (!v.isEmpty() && v.charAt(0) == '\uFEFF') {
            v = v.substring(1);
        }
        return v.trim();
    }

    /** 保留：供可能的合并单元格判断（当前模板未使用）。 */
    @SuppressWarnings("unused")
    private static boolean inMerged(Sheet sheet, int row, int col) {
        for (CellRangeAddress r : sheet.getMergedRegions()) {
            if (r.isInRange(row, col)) {
                return true;
            }
        }
        return false;
    }
}
