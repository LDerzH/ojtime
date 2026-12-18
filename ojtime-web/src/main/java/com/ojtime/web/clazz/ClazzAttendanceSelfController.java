package com.ojtime.web.clazz;

import com.ojtime.web.common.ApiResult;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.OffsetDateTime;
import java.util.List;

/** 学生端考勤自助接口：当前登录学生的进行中签到场次与「我的请假」。 */
@RestController
@RequestMapping("/api/attendance")
public class ClazzAttendanceSelfController {
    private final ClazzAttendanceService attendance;

    public ClazzAttendanceSelfController(ClazzAttendanceService attendance) {
        this.attendance = attendance;
    }

    record LeaveApply(long clazzId, Long sessionId, OffsetDateTime beginsAt, OffsetDateTime endsAt, String reason) {}

    @GetMapping("/active")
    public ApiResult<List<ClazzAttendanceService.ActiveAttendance>> active() {
        return ApiResult.ok(attendance.active());
    }

    @GetMapping("/leaves")
    public ApiResult<List<ClazzAttendanceService.MyLeave>> leaves() {
        return ApiResult.ok(attendance.myLeaves());
    }

    @PostMapping("/leaves")
    public ApiResult<Long> applyLeave(@RequestBody LeaveApply input) {
        return ApiResult.ok(attendance.leave(input.clazzId(), input.sessionId(),
                input.beginsAt(), input.endsAt(), input.reason()));
    }

    @DeleteMapping("/leaves/{leaveId}")
    public ApiResult<Void> cancelLeave(@PathVariable long leaveId) {
        attendance.cancelLeave(leaveId);
        return ApiResult.ok(null);
    }
}
