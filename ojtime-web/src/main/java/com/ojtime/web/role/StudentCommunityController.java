package com.ojtime.web.role;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.ojtime.web.audit.Audit;
import com.ojtime.web.audit.AuditContext;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.auth.perm.RolePermissions;
import com.ojtime.web.clazz.CampusScope;
import com.ojtime.web.common.ApiResult;
import com.ojtime.web.record.entity.User;
import com.ojtime.web.record.mapper.UserMapper;
import com.ojtime.web.role.mapper.UserRoleMapper;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/admin/users/{id}/student-community")
public class StudentCommunityController {
    private final UserMapper users;
    private final UserRoleMapper userRoles;
    private final RolePermissionResolver permissions;
    private final CampusScope campus;

    public StudentCommunityController(UserMapper users, UserRoleMapper userRoles,
                                      RolePermissionResolver permissions, CampusScope campus) {
        this.users = users;
        this.userRoles = userRoles;
        this.permissions = permissions;
        this.campus = campus;
    }

    @GetMapping
    public ApiResult<StudentCommunityGrant> get(@PathVariable Long id) {
        CurrentUser actor = PermissionService.requireAny(PermKeys.STUDENT_COMMUNITY_ASSIGN, PermKeys.ROLE_MANAGE);
        requireStudent(actor, users.selectById(id));
        return ApiResult.ok(currentGrant(id));
    }

    @PutMapping
    @Transactional
    @Audit(action = "user.student.community.set", targetType = "user", idArg = 0)
    public ApiResult<StudentCommunityGrant> set(@PathVariable Long id, @RequestBody StudentCommunityGrant grant) {
        CurrentUser actor = PermissionService.requireAny(PermKeys.STUDENT_COMMUNITY_ASSIGN, PermKeys.ROLE_MANAGE);
        User student = users.selectOne(new LambdaQueryWrapper<User>().eq(User::getId, id).last("FOR UPDATE"));
        requireStudent(actor, student);
        AuditContext.before(currentGrant(id));
        if (grant.anyEnabled()) {
            userRoles.saveStudentCommunityGrant(id, student.getCampusId(),
                    grant.solutionReview(), grant.problemEdit(),
                    grant.problemData(), grant.recordRejudge(),
                    grant.discussReview(), grant.contentReview());
        } else {
            userRoles.deleteStudentCommunityGrant(id, student.getCampusId());
        }
        return ApiResult.ok(grant);
    }

    private StudentCommunityGrant currentGrant(Long id) {
        StudentCommunityGrant grant = userRoles.studentCommunityGrant(id);
        return grant == null ? StudentCommunityGrant.none() : grant;
    }

    private void requireStudent(CurrentUser actor, User student) {
        if (student == null || actor.id().equals(student.getId()) || student.getCampusId() == null
                || permissions.isProtectedUser(student)
                || !campus.withinCampus(actor, student.getCampusId(), PermKeys.USER_MANAGE_SCHOOL)) {
            throw new AccessDeniedException("只能分配权限给管理范围内的学生");
        }
        var roles = permissions.rolesOfUser(student.getId());
        boolean normalStudent = roles.stream().anyMatch(r -> UserRoleService.STUDENT.equals(r.getName()));
        boolean restricted = roles.stream().anyMatch(r -> UserRoleService.RESTRICTED_STUDENT.equals(r.getName()));
        if (!normalStudent || restricted || RolePermissions.canSeeRealname(
                permissions.effectivePermissions(student.getId(), student.getPermission()))) {
            throw new AccessDeniedException("只可为普通学生分配协作权限");
        }
    }
}
