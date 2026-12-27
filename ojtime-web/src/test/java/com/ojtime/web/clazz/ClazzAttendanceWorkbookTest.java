package com.ojtime.web.clazz;

import com.ojtime.web.clazz.ClazzAttendanceService.Detail;
import com.ojtime.web.clazz.ClazzAttendanceService.ExportData;
import com.ojtime.web.clazz.ClazzAttendanceService.Session;
import com.ojtime.web.clazz.ClazzAttendanceService.Student;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ClazzAttendanceWorkbookTest {
    @Test
    void rangeUsesBeijingDatesAndTheRosterOfEachSession() throws IOException {
        Detail morning = session(11, "2026-12-13T17:00:00Z", student(1, "PRESENT", false));
        Detail afternoon = session(12, "2026-12-14T06:00:00Z",
                student(1, "ABSENT", false), student(2, "PENDING", false));
        Detail wednesday = session(13, "2026-12-16T02:00:00Z", student(2, "VERIFY", true));
        var data = new ExportData("甲班", List.of(morning, afternoon, wednesday));

        try (var book = read(data, LocalDate.parse("2026-12-14"), LocalDate.parse("2026-12-16"))) {
            assertEquals(List.of("考勤总览", "2026-12-14", "2026-12-15", "2026-12-16"),
                    IntStream.range(0, book.getNumberOfSheets()).mapToObj(book::getSheetName).toList());
            var overview = book.getSheetAt(0);
            assertEquals("文化课班级", overview.getRow(0).getCell(3).getStringCellValue());
            assertEquals("高一1班", overview.getRow(1).getCell(3).getStringCellValue());
            assertEquals("01:00:00 已签到\n14:00:00 旷课", overview.getRow(1).getCell(4).getStringCellValue());
            assertEquals("01:00:00 未纳入\n14:00:00 待审批", overview.getRow(2).getCell(4).getStringCellValue());
            assertTrue(overview.getRow(1).getCell(4).getCellStyle().getWrapText());
            assertEquals("未点名", overview.getRow(1).getCell(5).getStringCellValue());
            assertEquals("未纳入", overview.getRow(1).getCell(6).getStringCellValue());
            assertEquals("待核实", overview.getRow(2).getCell(6).getStringCellValue());
            assertEquals("当天未点名", book.getSheetAt(2).getRow(1).getCell(0).getStringCellValue());

            var monday = book.getSheetAt(1);
            assertEquals(3, monday.getLastRowNum());
            assertEquals("文化课班级", monday.getRow(0).getCell(4).getStringCellValue());
            assertEquals("高一1班", monday.getRow(1).getCell(4).getStringCellValue());
            assertEquals("12", monday.getRow(1).getCell(8).getStringCellValue());
            assertEquals(1, monday.getRow(1).getCell(5).getLocalDateTimeCellValue().getHour());
            var wednesdayDetail = book.getSheetAt(3);
            assertEquals("网段不符", wednesdayDetail.getRow(1).getCell(11).getStringCellValue());
            assertFalse(wednesdayDetail.getRow(1).getCell(11).getStringCellValue().contains("221."));
        }
    }

    @Test
    void supportsEmptyRangesAndTheExistingSingleSessionExport() throws IOException {
        var day = LocalDate.parse("2026-12-14");
        try (var book = read(new ExportData("甲班", List.of()), day, day)) {
            assertEquals(2, book.getNumberOfSheets());
            assertEquals("所选日期暂无点名名单", book.getSheetAt(0).getRow(1).getCell(0).getStringCellValue());
            assertEquals("当天未点名", book.getSheetAt(1).getRow(1).getCell(0).getStringCellValue());
        }
        var data = new ExportData("甲班", List.of(session(11, "2026-12-14T01:00:00Z", student(1, "LEAVE", false))));
        try (var book = read(data, null, null)) {
            assertEquals(1, book.getNumberOfSheets());
            assertEquals("班级考勤", book.getSheetName(0));
            assertEquals("已请假", book.getSheetAt(0).getRow(1).getCell(10).getStringCellValue());
        }
    }

    private static Detail session(long id, String startedAt, Student... students) {
        var start = OffsetDateTime.parse(startedAt);
        return new Detail(new Session(id, start, start.plusMinutes(5), null), false, start.plusDays(1),
                List.of(students));
    }

    private static Student student(long id, String status, boolean networkMismatch) {
        String seat = "PRESENT".equals(status) ? "12" : null;
        var signed = seat == null ? null : OffsetDateTime.parse("2026-12-13T17:02:00Z");
        return new Student(id, "student" + id, "学生" + id, "高一" + id + "班", seat, signed, null, false, "221.1.2.3",
                status, false, false, networkMismatch, false, false);
    }

    private static XSSFWorkbook read(ExportData data, LocalDate from, LocalDate to) throws IOException {
        return new XSSFWorkbook(new ByteArrayInputStream(ClazzAttendanceWorkbook.write(data, from, to)));
    }
}
