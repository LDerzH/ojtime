package com.ojtime.web.clazz;

import com.ojtime.web.clazz.ClazzAttendanceService.Detail;
import com.ojtime.web.clazz.ClazzAttendanceService.ExportData;
import com.ojtime.web.clazz.ClazzAttendanceService.Student;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.IndexedColors;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.VerticalAlignment;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

import static com.ojtime.web.clazz.ClazzAttendanceService.ATTENDANCE_ZONE;

final class ClazzAttendanceWorkbook {
    private static final String[] ROSTER_COLUMNS = {"学生ID", "用户名", "姓名", "文化课班级"};
    private static final String[] DETAIL_COLUMNS = {
            "班级", "学生ID", "用户名", "姓名", "文化课班级", "点名时间", "截止时间", "签到时间", "座位号", "登录时间", "考勤状态", "异常提示"
    };
    private static final int[] DETAIL_WIDTHS = {22, 14, 20, 15, 16, 22, 22, 22, 12, 22, 15, 30};
    private static final DateTimeFormatter DAY_LABEL = DateTimeFormatter.ofPattern("uuuu-MM-dd E", Locale.SIMPLIFIED_CHINESE);
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm:ss");

    private final XSSFWorkbook book;
    private final CellStyle heading;
    private final CellStyle wrapped;
    private final CellStyle timestamp;

    private ClazzAttendanceWorkbook(XSSFWorkbook book) {
        this.book = book;
        heading = book.createCellStyle();
        heading.setFillForegroundColor(IndexedColors.PALE_BLUE.getIndex());
        heading.setFillPattern(FillPatternType.SOLID_FOREGROUND);
        var font = book.createFont();
        font.setBold(true);
        heading.setFont(font);
        wrapped = book.createCellStyle();
        wrapped.setWrapText(true);
        wrapped.setVerticalAlignment(VerticalAlignment.TOP);
        timestamp = book.createCellStyle();
        timestamp.setDataFormat(book.createDataFormat().getFormat("yyyy-mm-dd hh:mm:ss"));
    }

    static byte[] write(ExportData data, LocalDate from, LocalDate to) throws IOException {
        try (XSSFWorkbook book = new XSSFWorkbook(); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            var workbook = new ClazzAttendanceWorkbook(book);
            if (from == null) {
                workbook.detail("班级考勤", data.clazzName(), data.sessions());
            } else {
                workbook.range(data, from.datesUntil(to.plusDays(1)).toList());
            }
            book.write(output);
            return output.toByteArray();
        }
    }

    private void range(ExportData data, List<LocalDate> dates) {
        Map<LocalDate, List<Detail>> byDate = data.sessions().stream()
                .collect(Collectors.groupingBy(detail -> local(detail.session().startedAt()).toLocalDate()));
        Map<Long, Student> identities = new HashMap<>();
        Map<Long, Map<Long, String>> statuses = new HashMap<>();
        for (Detail detail : data.sessions()) {
            for (Student row : detail.students()) {
                identities.merge(row.userId(), row, (previous, current) -> {
                    boolean takeCurrent = current.realname() != null && !current.realname().isBlank();
                    Student base = takeCurrent ? current : previous;
                    Student other = takeCurrent ? previous : current;
                    String cc = (base.cultureClass() != null && !base.cultureClass().isBlank())
                            ? base.cultureClass() : other.cultureClass();
                    if (java.util.Objects.equals(cc, base.cultureClass())) return base;
                    return new Student(base.userId(), base.username(), base.realname(), cc, base.seat(),
                            base.signedAt(), base.loginAt(), base.loginAfterStart(), base.ip(), base.status(),
                            base.reportedName(), base.seatConflict(), base.networkMismatch(),
                            base.sharedIp(), base.deviceShared());
                });
                statuses.computeIfAbsent(row.userId(), id -> new HashMap<>())
                        .put(detail.session().id(), label(row.status()));
            }
        }

        Sheet overview = book.createSheet("考勤总览");
        Row header = overview.createRow(0);
        for (int index = 0; index < ROSTER_COLUMNS.length; index++) {
            heading(header, index, ROSTER_COLUMNS[index], index == 1 ? 20 : (index == 3 ? 16 : 15));
        }
        for (int index = 0; index < dates.size(); index++) {
            heading(header, index + ROSTER_COLUMNS.length, dates.get(index).format(DAY_LABEL), 24);
        }
        overview.createFreezePane(ROSTER_COLUMNS.length, 1);

        List<Student> roster = identities.values().stream()
                .sorted(Comparator.comparing(Student::username, String.CASE_INSENSITIVE_ORDER)
                        .thenComparingLong(Student::userId))
                .toList();
        if (roster.isEmpty()) {
            overview.createRow(1).createCell(0).setCellValue("所选日期暂无点名名单");
        }
        int rowIndex = 1;
        for (Student student : roster) {
            Row row = overview.createRow(rowIndex++);
            row.createCell(0).setCellValue(Long.toString(student.userId()));
            row.createCell(1).setCellValue(student.username());
            row.createCell(2).setCellValue(student.realname());
            row.createCell(3).setCellValue(student.cultureClass() == null ? "" : student.cultureClass());
            int lineCount = 1;
            for (int index = 0; index < dates.size(); index++) {
                List<Detail> day = byDate.getOrDefault(dates.get(index), List.of());
                var cell = row.createCell(index + ROSTER_COLUMNS.length);
                cell.setCellStyle(wrapped);
                cell.setCellValue(dayStatus(day, statuses.get(student.userId())));
                lineCount = Math.max(lineCount, day.size());
            }
            row.setHeightInPoints(Math.min(408, lineCount * 15f + 3));
        }

        for (LocalDate date : dates) {
            detail(date.toString(), data.clazzName(), byDate.getOrDefault(date, List.of()));
        }
    }

    private static String dayStatus(List<Detail> details, Map<Long, String> statuses) {
        if (details.isEmpty()) return "未点名";
        if (details.size() == 1) return statuses.getOrDefault(details.getFirst().session().id(), "未纳入");
        return details.stream()
                .map(detail -> local(detail.session().startedAt()).format(CLOCK) + " "
                        + statuses.getOrDefault(detail.session().id(), "未纳入"))
                .collect(Collectors.joining("\n"));
    }

    private void detail(String title, String clazzName, List<Detail> details) {
        Sheet sheet = book.createSheet(title);
        Row header = sheet.createRow(0);
        for (int index = 0; index < DETAIL_COLUMNS.length; index++) {
            heading(header, index, DETAIL_COLUMNS[index], DETAIL_WIDTHS[index]);
        }
        sheet.createFreezePane(0, 1);
        if (details.isEmpty()) {
            sheet.createRow(1).createCell(0).setCellValue("当天未点名");
            return;
        }
        int index = 1;
        for (Detail detail : details) {
            if (detail.students().isEmpty()) {
                Row row = sheet.createRow(index++);
                row.createCell(0).setCellValue(clazzName);
                time(row, 5, detail.session().startedAt());
                time(row, 6, detail.session().deadline());
                row.createCell(10).setCellValue("本次点名无学生");
                continue;
            }
            for (Student student : detail.students()) {
                Row row = sheet.createRow(index++);
                row.createCell(0).setCellValue(clazzName);
                row.createCell(1).setCellValue(Long.toString(student.userId()));
                row.createCell(2).setCellValue(student.username());
                row.createCell(3).setCellValue(student.realname());
                row.createCell(4).setCellValue(student.cultureClass() == null ? "" : student.cultureClass());
                time(row, 5, detail.session().startedAt());
                time(row, 6, detail.session().deadline());
                time(row, 7, student.signedAt());
                row.createCell(8).setCellValue(student.seat());
                time(row, 9, student.loginAt());
                row.createCell(10).setCellValue(label(student.status()));
                row.createCell(11).setCellValue(anomalies(student));
            }
        }
    }

    private void heading(Row header, int column, String value, int width) {
        var cell = header.createCell(column);
        cell.setCellValue(value);
        cell.setCellStyle(heading);
        header.getSheet().setColumnWidth(column, width * 256);
    }

    private void time(Row row, int column, OffsetDateTime value) {
        if (value == null) return;
        var cell = row.createCell(column);
        cell.setCellValue(local(value));
        cell.setCellStyle(timestamp);
    }

    private static LocalDateTime local(OffsetDateTime value) {
        return value.atZoneSameInstant(ATTENDANCE_ZONE).toLocalDateTime();
    }

    private static String label(String status) {
        return switch (status) {
            case "PRESENT" -> "已签到";
            case "LEAVE" -> "已请假";
            case "VERIFY" -> "待核实";
            case "PENDING" -> "待审批";
            case "ABSENT" -> "旷课";
            case "WAITING" -> "未签到";
            default -> status;
        };
    }

    private static String anomalies(Student row) {
        List<String> labels = new ArrayList<>();
        if (row.reportedName()) labels.add("姓名待核实");
        if (row.seatConflict()) labels.add("座位冲突");
        if (row.networkMismatch()) labels.add("网段不符");
        if (row.sharedIp()) labels.add("共享 IP");
        if (row.loginAfterStart()) labels.add("开签后登录");
        if (row.deviceShared()) labels.add("同设备多账号");
        return String.join("、", labels);
    }
}
