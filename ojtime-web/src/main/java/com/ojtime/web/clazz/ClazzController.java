package com.ojtime.web.clazz;

import com.ojtime.web.clazz.dto.AddMembersRequest;
import com.ojtime.web.clazz.dto.ClassScheduleSaveItem;
import com.ojtime.web.clazz.dto.ClassScheduleVO;
import com.ojtime.web.clazz.dto.ClazzCreateRequest;
import com.ojtime.web.clazz.dto.ClazzDetailVO;
import com.ojtime.web.clazz.dto.ClazzPageVO;
import com.ojtime.web.clazz.dto.ClazzUpdateRequest;
import com.ojtime.web.common.ApiResult;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 班级接口（阶段8：班级）。
 *
 * <p>全部接口需登录；读接口可见性（创建者/管理员/班内成员）在 service 层判定，
 * 写接口仅教师/管理员，学生调用返回 403。</p>
 */
@RestController
@RequestMapping("/api/clazz")
public class ClazzController {

    private final ClazzService clazzService;

    public ClazzController(ClazzService clazzService) {
        this.clazzService = clazzService;
    }

    /**
     * GET /api/clazz 我的班级分页列表。
     */
    @GetMapping
    public ApiResult<ClazzPageVO> list(@RequestParam(defaultValue = "1") long page,
                                       @RequestParam(defaultValue = "20") long size,
                                       @RequestParam(required = false) String keyword,
                                       @RequestParam(required = false) Long campusId) {
        return ApiResult.ok(clazzService.list(page, size, keyword, campusId));
    }

    /**
     * POST /api/clazz 创建班级（教师/管理员）。
     */
    @PostMapping
    public ApiResult<ClazzDetailVO> create(@RequestBody ClazzCreateRequest req) {
        return ApiResult.ok(clazzService.create(req));
    }

    /**
     * GET /api/clazz/{id} 班级详情（含成员列表）。
     */
    @GetMapping("/{id}")
    public ApiResult<ClazzDetailVO> getDetail(@PathVariable Long id) {
        return ApiResult.ok(clazzService.getDetail(id));
    }

    /**
     * PUT /api/clazz/{id} 更新班级（教师仅自己的班，管理员任意）。
     */
    @PutMapping("/{id}")
    public ApiResult<ClazzDetailVO> update(@PathVariable Long id, @RequestBody ClazzUpdateRequest req) {
        return ApiResult.ok(clazzService.update(id, req));
    }

    /**
     * DELETE /api/clazz/{id} 软删除班级。
     */
    @DeleteMapping("/{id}")
    public ApiResult<Void> delete(@PathVariable Long id) {
        clazzService.delete(id);
        return ApiResult.ok(null);
    }

    /**
     * POST /api/clazz/{id}/members 教师批量添加成员（学生唯一班会被后端拦截）。
     */
    @PostMapping("/{id}/members")
    public ApiResult<ClazzDetailVO> addMembers(@PathVariable Long id, @RequestBody AddMembersRequest req) {
        return ApiResult.ok(clazzService.addMembers(id, req == null ? null : req.getUserIds()));
    }

    /**
     * POST /api/clazz/{id}/teachers 把教师/管理员身份的用户绑进班级（阶段68）。
     *
     * <p>请求体 { userIds: [...] }；目标用户必须持身份权限点（identity.teacher/admin）。</p>
     */
    @PostMapping("/{id}/teachers")
    public ApiResult<ClazzDetailVO> addTeachers(@PathVariable Long id, @RequestBody AddMembersRequest req) {
        return ApiResult.ok(clazzService.addTeachers(id, req == null ? null : req.getUserIds()));
    }

    /**
     * GET /api/clazz/{id}/features 班级功能开关（教师/管理员）。
     */
    @GetMapping("/{id}/features")
    public ApiResult<Map<String, Boolean>> features(@PathVariable Long id) {
        return ApiResult.ok(clazzService.getFeatures(id));
    }

    /**
     * PUT /api/clazz/{id}/features 设置班级功能开关（班主任/管理员）。
     *
     * <p>请求体 { "shop": true|false }（feature → enabled）。</p>
     */
    @PutMapping("/{id}/features")
    public ApiResult<Map<String, Boolean>> updateFeatures(@PathVariable Long id,
                                                          @RequestBody(required = false) Map<String, Boolean> values) {
        return ApiResult.ok(clazzService.updateFeatures(id, values));
    }

    @GetMapping("/{id}/feature-settings")
    public ApiResult<ClazzService.FeatureSettings> featureSettings(@PathVariable Long id) {
        return ApiResult.ok(clazzService.getFeatureSettings(id));
    }

    @PutMapping("/{id}/feature-settings")
    public ApiResult<ClazzService.FeatureSettings> updateFeatureSettings(
            @PathVariable Long id, @RequestBody ClazzService.FeatureSettings settings) {
        return ApiResult.ok(clazzService.updateFeatureSettings(id, settings));
    }

    /**
     * GET /api/clazz/{id}/schedules 读取班级上课时间。
     */
    @GetMapping("/{id}/schedules")
    public ApiResult<java.util.List<ClassScheduleVO>> schedules(@PathVariable Long id) {
        return ApiResult.ok(clazzService.listSchedules(id));
    }

    /**
     * PUT /api/clazz/{id}/schedules 整体替换班级上课时间（教师仅自己的班，管理员任意）。
     *
     * <p>请求体为时间段数组：[{ dayOfWeek: 2, startTime: "18:20", endTime: "21:10" }, ...]</p>
     */
    @PutMapping("/{id}/schedules")
    public ApiResult<java.util.List<ClassScheduleVO>> updateSchedules(@PathVariable Long id,
                                                                  @RequestBody(required = false) java.util.List<ClassScheduleSaveItem> items) {
        return ApiResult.ok(clazzService.saveSchedules(id, items));
    }

    public record UpdateCultureClassRequest(String cultureClass) {}
    public record BatchUpdateCultureClassRequest(java.util.List<ClazzService.BatchCultureClassItem> items) {}

    /**
     * PUT /api/clazz/{id}/members/{userId}/culture-class 修改成员文化课班级（教师/管理员）。
     */
    @PutMapping("/{id}/members/{userId}/culture-class")
    public ApiResult<ClazzService.CultureClassVO> updateMemberCultureClass(
            @PathVariable Long id,
            @PathVariable Long userId,
            @RequestBody(required = false) UpdateCultureClassRequest req) {
        return ApiResult.ok(clazzService.updateMemberCultureClass(id, userId, req == null ? null : req.cultureClass()));
    }

    /**
     * PUT /api/clazz/{id}/members/culture-classes 批量修改本班学生的文化课班级（教师/管理员）。
     */
    @PutMapping("/{id}/members/culture-classes")
    public ApiResult<ClazzService.BatchCultureClassResultVO> batchUpdateMemberCultureClasses(
            @PathVariable Long id,
            @RequestBody(required = false) BatchUpdateCultureClassRequest req) {
        return ApiResult.ok(clazzService.batchUpdateMemberCultureClasses(id, req == null ? null : req.items()));
    }

    /**
     * DELETE /api/clazz/{id}/members/{userId} 移除成员（教师/管理员，或本人退出）。
     */
    @DeleteMapping("/{id}/members/{userId}")
    public ApiResult<Void> removeMember(@PathVariable Long id, @PathVariable Long userId) {
        clazzService.removeMember(id, userId);
        return ApiResult.ok(null);
    }

    /**
     * POST /api/clazz/{id}/leave 成员本人退出班级。
     */
    @PostMapping("/{id}/leave")
    public ApiResult<Void> leave(@PathVariable Long id) {
        clazzService.leave(id);
        return ApiResult.ok(null);
    }
}
