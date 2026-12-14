package com.ojtime.web.specialty;

import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.common.ApiResult;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/specialty-training")
public class SpecialtyTrainingController {
    private final SpecialtyTrainingService service;

    public SpecialtyTrainingController(SpecialtyTrainingService service) {
        this.service = service;
    }

    @ModelAttribute
    public void requireEnabled() {
        service.requireEnabled();
    }

    @GetMapping
    public ApiResult<List<SpecialtyTrainingService.Training>> list(@RequestParam(defaultValue = "false") boolean manage) {
        return ApiResult.ok(service.list(AuthUtils.requireUser(), manage));
    }

    @GetMapping("/classes")
    public ApiResult<List<Map<String, Object>>> classes() {
        return ApiResult.ok(service.classes(AuthUtils.requireUser()));
    }

    @PostMapping
    public ApiResult<Long> create(@RequestBody SpecialtyTrainingService.Draft draft) {
        return ApiResult.ok(service.save(AuthUtils.requireUser(), null, draft));
    }

    @PutMapping("/{id}")
    public ApiResult<Long> update(@PathVariable long id, @RequestBody SpecialtyTrainingService.Draft draft) {
        return ApiResult.ok(service.save(AuthUtils.requireUser(), id, draft));
    }

    @GetMapping("/{id}/stages")
    public ApiResult<List<SpecialtyTrainingService.StageView>> stages(
            @PathVariable long id, @RequestParam(defaultValue = "false") boolean manage) {
        return ApiResult.ok(service.stages(id, AuthUtils.requireUser(), manage));
    }

    @PostMapping("/{id}/assign")
    public ApiResult<Void> assign(@PathVariable long id, @RequestBody List<Long> classes) {
        service.assign(id, AuthUtils.requireUser(), classes);
        return ApiResult.ok(null);
    }

    public record StudentAssignment(Long clazzId, List<Long> studentIds) {}

    @GetMapping("/classes/{clazz}/students")
    public ApiResult<List<SpecialtyTrainingService.Candidate>> candidates(@PathVariable long clazz) {
        return ApiResult.ok(service.candidates(clazz, AuthUtils.requireUser()));
    }

    @PostMapping("/{id}/assign-students")
    public ApiResult<Void> assignStudents(@PathVariable long id, @RequestBody StudentAssignment request) {
        service.assignStudents(id, AuthUtils.requireUser(), request.clazzId(), request.studentIds());
        return ApiResult.ok(null);
    }

    @GetMapping("/{id}/students/{student}")
    public ApiResult<List<SpecialtyTrainingService.StageView>> studentStages(@PathVariable long id, @PathVariable long student) {
        return ApiResult.ok(service.studentStages(id, student, AuthUtils.requireUser()));
    }

    @GetMapping("/{id}/stages/{stage}/submissions")
    public ApiResult<List<SpecialtyTrainingService.Submission>> submissions(@PathVariable long id, @PathVariable long stage,
                                                                           @RequestParam(required = false) Long student) {
        return ApiResult.ok(service.submissions(id, stage, student, AuthUtils.requireUser()));
    }

    @GetMapping("/{id}/assigned")
    public ApiResult<Boolean> assigned(@PathVariable long id) {
        return ApiResult.ok(service.assigned(id, AuthUtils.requireUser()));
    }

    @GetMapping("/{id}/students")
    public ApiResult<List<SpecialtyTrainingService.Student>> students(@PathVariable long id) {
        return ApiResult.ok(service.students(id, AuthUtils.requireUser()));
    }
}
