package com.ojtime.web.admin;

import java.util.ArrayList;
import java.util.List;

/**
 * 极简但严谨的 CSV 解析（RFC 4180），供「批量导入用户」使用。
 *
 * <p>特性：</p>
 * <ul>
 *   <li>UTF-8（自动剥除首部 BOM），兼容 Excel 导出的带 BOM 文件；</li>
 *   <li>支持双引号包裹字段：字段内可含逗号、换行（CRLF / LF / CR）与转义双引号（{@code ""}）；</li>
 *   <li>记录每条记录的<b>物理行号</b>（1 起），供预览/导入回显，便于用户定位；</li>
 *   <li>空行（所有字段皆空）会被跳过（不产生记录）。</li>
 * </ul>
 *
 * <p>不做数值/类型转换，只负责「文本 → 二维字段」。注释行（首字段以 {@code #} 开头）由调用方决定是否忽略。</p>
 */
public final class CsvSupport {

    private CsvSupport() {
    }

    /** 一条 CSV 记录：物理行号 + 字段列表。 */
    public static final class Record {
        private final int line;
        private final List<String> cells;

        Record(int line, List<String> cells) {
            this.line = line;
            this.cells = cells;
        }

        /** 记录起始的物理行号（1 起；含表头）。 */
        public int line() {
            return line;
        }

        /** 字段列表（长度 >= 1）。 */
        public List<String> cells() {
            return cells;
        }
    }

    /**
     * 解析 CSV 文本。
     *
     * @param text 原始文本（可含 BOM、CRLF）
     * @return 记录列表（已跳过纯空行）
     */
    public static List<Record> parse(String text) {
        List<Record> out = new ArrayList<>();
        if (text == null || text.isEmpty()) {
            return out;
        }
        // 剥除 UTF-8 BOM
        if (text.charAt(0) == '\uFEFF') {
            text = text.substring(1);
        }

        int n = text.length();
        int i = 0;
        int line = 1;          // 当前物理行号
        int recordLine = 1;    // 当前记录起始行
        StringBuilder field = new StringBuilder();
        List<String> cells = new ArrayList<>();
        boolean inQuotes = false;
        boolean fieldStarted = false; // 是否已开始过字段（用于判定空行/引号位置）

        while (i < n) {
            char c = text.charAt(i);
            if (inQuotes) {
                if (c == '"') {
                    if (i + 1 < n && text.charAt(i + 1) == '"') {
                        field.append('"');
                        i += 2;
                    } else {
                        inQuotes = false;
                        i++;
                    }
                } else {
                    if (c == '\n') {
                        line++;
                    }
                    field.append(c);
                    i++;
                }
                continue;
            }
            // 非引号内
            switch (c) {
                case '"' -> {
                    if (field.length() == 0) {
                        inQuotes = true;
                        fieldStarted = true;
                    } else {
                        // 字段中间的裸引号：宽容处理，按字面量追加
                        field.append('"');
                    }
                    i++;
                }
                case ',' -> {
                    cells.add(field.toString());
                    field.setLength(0);
                    fieldStarted = true;
                    i++;
                }
                case '\r' -> {
                    // 吞掉 \r\n 中的 \r，交由 \n 收尾；孤立 \r 亦视为换行
                    if (i + 1 < n && text.charAt(i + 1) == '\n') {
                        i++;
                    } else {
                        i++;
                        recordLine = endRecord(out, cells, field, recordLine, line);
                        line++;
                    }
                }
                case '\n' -> {
                    i++;
                    recordLine = endRecord(out, cells, field, recordLine, line);
                    line++;
                }
                default -> {
                    field.append(c);
                    fieldStarted = true;
                    i++;
                }
            }
        }
        // 收尾最后一条
        if (fieldStarted || !cells.isEmpty() || field.length() > 0) {
            endRecord(out, cells, field, recordLine, line);
        }
        return out;
    }

    private static int endRecord(List<Record> out, List<String> cells, StringBuilder field,
                                 int recordLine, int currentLine) {
        cells.add(field.toString());
        field.setLength(0);
        if (!isBlankRecord(cells)) {
            out.add(new Record(recordLine, new ArrayList<>(cells)));
        }
        cells.clear();
        return currentLine + 1;
    }

    private static boolean isBlankRecord(List<String> cells) {
        for (String c : cells) {
            if (c != null && !c.trim().isEmpty()) {
                return false;
            }
        }
        return true;
    }
}
