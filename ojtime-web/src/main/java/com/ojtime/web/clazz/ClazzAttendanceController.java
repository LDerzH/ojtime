package com.ojtime.web.clazz;

import com.ojtime.web.common.ApiResult;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

@RestController
@RequestMapping("/api/clazz/{clazzId}/attendance")
public class ClazzAttendanceController {
    private final ClazzAttendanceService attendance;

    public ClazzAttendanceController(ClazzAttendanceService attendance) {
        this.attendance = attendance;
    }

    record Start(int minutes, String network) {}
    record Deadline(boolean close, int minutes) {}
    record Sign(String seat, String name, String deviceId) {}
    record Leave(Long sessionId, OffsetDateTime beginsAt, OffsetDateTime endsAt, String reason) {}
    record Review(boolean approved) {}
    record Correction(String status, String reason, String seat) {}
    record SeatLayoutInput(ClazzAttendanceService.SeatLayout layout, boolean rememberRoom) {}

    @GetMapping
    public ApiResult<ClazzAttendanceService.Overview> overview(@PathVariable long clazzId,
            @RequestParam(required = false) Long before) {
        return ApiResult.ok(attendance.overview(clazzId, before));
    }

    @GetMapping("/export")
    public ResponseEntity<byte[]> export(@PathVariable long clazzId,
            @RequestParam(required = false) Long sessionId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) throws IOException {
        var data = attendance.export(clazzId, sessionId, from, to);
        String period = sessionId == null ? from + "_" + to : sessionId.toString();
        String filename = data.clazzName().replaceAll("[\\p{Cntrl}\\\\/:*?\"<>|]", "_") + "-考勤-" + period + ".xlsx";
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(filename, StandardCharsets.UTF_8).build().toString())
                .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .body(ClazzAttendanceWorkbook.write(data, from, to));
    }

    @GetMapping("/sessions/{sessionId}")
    public ApiResult<ClazzAttendanceService.Detail> detail(@PathVariable long clazzId, @PathVariable long sessionId) {
        return ApiResult.ok(attendance.detail(clazzId, sessionId));
    }

    @GetMapping("/sessions/{sessionId}/seat-layout")
    public ResponseEntity<ApiResult<ClazzAttendanceService.SeatLayouts>> seatLayout(
            @PathVariable long clazzId, @PathVariable long sessionId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResult.ok(attendance.seatLayouts(clazzId, sessionId)));
    }

    @PutMapping("/sessions/{sessionId}/seat-layout")
    public ApiResult<ClazzAttendanceService.SeatLayout> saveSeatLayout(@PathVariable long clazzId,
            @PathVariable long sessionId, @RequestBody SeatLayoutInput input) {
        return ApiResult.ok(attendance.saveSeatLayout(clazzId, sessionId, input.layout(), input.rememberRoom()));
    }

    @PostMapping("/sessions")
    public ApiResult<Long> start(@PathVariable long clazzId, @RequestBody Start input) {
        return ApiResult.ok(attendance.start(clazzId, input.minutes(), input.network()));
    }

    @PostMapping("/sessions/{sessionId}/deadline")
    public ApiResult<Void> deadline(@PathVariable long clazzId, @PathVariable long sessionId, @RequestBody Deadline input) {
        attendance.deadline(clazzId, sessionId, input.close(), input.minutes());
        return ApiResult.ok(null);
    }

    @PostMapping("/sessions/{sessionId}/sign")
    public ApiResult<Void> sign(@PathVariable long clazzId, @PathVariable long sessionId,
            @RequestBody Sign input, HttpServletRequest request) {
        attendance.sign(clazzId, sessionId, input.seat(), input.name(), input.deviceId(), request);
        return ApiResult.ok(null);
    }

    @PostMapping("/sessions/{sessionId}/students/{studentId}")
    public ApiResult<Void> correct(@PathVariable long clazzId, @PathVariable long sessionId,
            @PathVariable long studentId, @RequestBody Correction input) {
        attendance.correct(clazzId, sessionId, studentId, input.status(), input.reason(), input.seat());
        return ApiResult.ok(null);
    }

    @GetMapping("/sessions/{sessionId}/students/{studentId}/changes")
    public ApiResult<List<ClazzAttendanceService.Change>> changes(@PathVariable long clazzId,
            @PathVariable long sessionId, @PathVariable long studentId) {
        return ApiResult.ok(attendance.changes(clazzId, sessionId, studentId));
    }

    @PostMapping("/leaves")
    public ApiResult<Void> leave(@PathVariable long clazzId, @RequestBody Leave input) {
        attendance.leave(clazzId, input.sessionId(), input.beginsAt(), input.endsAt(), input.reason());
        return ApiResult.ok(null);
    }

    @PostMapping("/leaves/{leaveId}")
    public ApiResult<Void> review(@PathVariable long clazzId, @PathVariable long leaveId, @RequestBody Review input) {
        attendance.review(clazzId, leaveId, input.approved());
        return ApiResult.ok(null);
    }
}
