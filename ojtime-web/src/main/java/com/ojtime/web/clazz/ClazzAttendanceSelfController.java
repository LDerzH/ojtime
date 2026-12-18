package com.ojtime.web.clazz;

import com.ojtime.web.common.ApiResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 学生端考勤自助接口：仅返回当前登录学生正在进行的签到场次。 */
@RestController
@RequestMapping("/api/attendance")
public class ClazzAttendanceSelfController {
    private final ClazzAttendanceService attendance;

    public ClazzAttendanceSelfController(ClazzAttendanceService attendance) {
        this.attendance = attendance;
    }

    @GetMapping("/active")
    public ApiResult<List<ClazzAttendanceService.ActiveAttendance>> active() {
        return ApiResult.ok(attendance.active());
    }
}
