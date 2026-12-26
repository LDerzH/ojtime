package com.ojtime.web.grade;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.ojtime.web.audit.Audit;
import com.ojtime.web.audit.AuditContext;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.campus.CampusService;
import com.ojtime.web.clazz.CampusScope;
import com.ojtime.web.clazz.entity.Clazz;
import com.ojtime.web.clazz.mapper.ClazzMapper;
import com.ojtime.web.common.ResourceNotFoundException;
import com.ojtime.web.grade.dto.GradeUpsertRequest;
import com.ojtime.web.grade.dto.GradeVO;
import com.ojtime.web.grade.entity.Grade;
import com.ojtime.web.grade.mapper.GradeMapper;
import com.ojtime.web.record.entity.User;
import com.ojtime.web.record.mapper.UserMapper;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 年级字典服务（阶段49）。
 *
 * <p>实名认证与教学班（clazz）的年级下拉都读本字典。约定：</p>
 * <ul>
 *   <li>读启用项（下拉用）：任意登录用户可读（{@link #listEnabled()}）。</li>
 *   <li>读全部 / 增删改：需权限点 {@link PermKeys#GRADE_MANAGE}。</li>
 *   <li>删除：若该年级仍被用户（{@code users.grade_id}）或教学班（{@code clazz.grade_id}）
 *       引用则拒绝（避免悬空引用），提示改用「停用」。</li>
 * </ul>
 */
@Service
public class GradeService {

    private static final int MAX_NAME_LEN = 32;

    private final GradeMapper gradeMapper;
    private final UserMapper userMapper;
    private final ClazzMapper clazzMapper;
    private final CampusScope campusScope;
    private final CampusService campusService;

    public GradeService(GradeMapper gradeMapper, UserMapper userMapper, ClazzMapper clazzMapper,
                        CampusScope campusScope, CampusService campusService) {
        this.gradeMapper = gradeMapper;
        this.userMapper = userMapper;
        this.clazzMapper = clazzMapper;
        this.campusScope = campusScope;
        this.campusService = campusService;
    }

    // ------------------------------------------------------------------
    // 读
    // ------------------------------------------------------------------

    /** 启用中的年级（下拉用；按 sort, id 升序）。任意登录用户可读。 */
    public List<GradeVO> listEnabled() {
        return listEnabled(null);
    }

    /**
     * 启用中的年级（下拉用），按校区过滤。
     *
     * <p>campusId 传了就按它过滤（下拉联动：校区 → 年级）；
     * 不传则按当前用户所属校区（可跨校区者 = 全部）。</p>
     */
    public List<GradeVO> listEnabled(Long campusId) {
        CurrentUser cu = AuthUtils.currentUser();
        Long scope = campusId != null ? campusId
                : (campusScope.canCross(cu, PermKeys.GRADE_MANAGE_SCHOOL) ? null : campusScope.campusIdOf(cu));
        LambdaQueryWrapper<Grade> qw = new LambdaQueryWrapper<Grade>().eq(Grade::getEnabled, true);
        if (scope != null) {
            qw.eq(Grade::getCampusId, scope);
        }
        qw.orderByAsc(Grade::getSort).orderByAsc(Grade::getId);
        return toVOs(gradeMapper.selectList(qw));
    }

    /** 全部年级（管理页用；需 grade.manage）。 */
    public List<GradeVO> listAll() {
        return listAll(null);
    }

    /**
     * 全部年级（管理页用；需 grade.manage），按校区过滤。
     *
     * <p>校区级（grade.manage）只看本校区；校级（grade.manage.school）可传入任意校区，
     * 不传 = 全部校区。</p>
     */
    public List<GradeVO> listAll(Long campusId) {
        CurrentUser cu = PermissionService.require(PermKeys.GRADE_MANAGE, "无权限管理年级字典");
        Long scope = campusScope.resolve(cu, campusId, PermKeys.GRADE_MANAGE_SCHOOL);
        LambdaQueryWrapper<Grade> qw = new LambdaQueryWrapper<Grade>();
        if (scope != null) {
            qw.eq(Grade::getCampusId, scope);
        }
        qw.orderByAsc(Grade::getSort).orderByAsc(Grade::getId);
        return toVOs(gradeMapper.selectList(qw));
    }

    // ------------------------------------------------------------------
    // 写
    // ------------------------------------------------------------------

    @Audit(action = "grade.create", targetType = "grade")
    @Transactional
    public GradeVO create(GradeUpsertRequest req) {
        CurrentUser cu = PermissionService.require(PermKeys.GRADE_MANAGE, "无权限管理年级字典");
        if (req == null) {
            throw new IllegalArgumentException("请求体不能为空");
        }
        String name = normalizeName(req.getName(), true);
        Long campusId = resolveWriteCampus(cu, req.getCampusId());
        if (existsName(name, null, campusId)) {
            throw new IllegalArgumentException("该校区的年级已存在: " + name);
        }
        Grade g = new Grade();
        g.setCampusId(campusId);
        g.setName(name);
        g.setSort(req.getSort() == null ? 0 : req.getSort());
        g.setEnabled(req.getEnabled() == null || req.getEnabled());
        g.setCreatedAt(OffsetDateTime.now());
        g.setUpdatedAt(OffsetDateTime.now());
        gradeMapper.insert(g);
        return toVO(g);
    }

    @Audit(action = "grade.update", targetType = "grade", idArg = 0)
    @Transactional
    public GradeVO update(Long id, GradeUpsertRequest req) {
        PermissionService.require(PermKeys.GRADE_MANAGE, "无权限管理年级字典");
        CurrentUser cu = PermissionService.require(PermKeys.GRADE_MANAGE, "无权限管理年级字典");
        Grade g = gradeMapper.selectById(id);
        if (g == null) {
            throw new ResourceNotFoundException("年级不存在: id=" + id);
        }
        assertSameCampus(cu, g);
        AuditContext.before(g);
        if (req == null) {
            throw new IllegalArgumentException("请求体不能为空");
        }
        if (req.getName() != null) {
            String name = normalizeName(req.getName(), true);
            if (existsName(name, id, g.getCampusId())) {
                throw new IllegalArgumentException("该校区的年级已存在: " + name);
            }
            g.setName(name);
        }
        if (req.getSort() != null) {
            g.setSort(req.getSort());
        }
        if (req.getEnabled() != null) {
            g.setEnabled(req.getEnabled());
        }
        g.setUpdatedAt(OffsetDateTime.now());
        gradeMapper.updateById(g);
        return toVO(g);
    }

    /** 删除年级（被用户 / 教学班引用时拒绝，建议改用停用）。 */
    @Audit(action = "grade.delete", targetType = "grade", idArg = 0)
    @Transactional
    public void delete(Long id) {
        CurrentUser cu = PermissionService.require(PermKeys.GRADE_MANAGE, "无权限管理年级字典");
        Grade g = gradeMapper.selectById(id);
        if (g == null) {
            throw new ResourceNotFoundException("年级不存在: id=" + id);
        }
        assertSameCampus(cu, g);
        AuditContext.before(g);
        Long userRefs = userMapper.selectCount(new LambdaQueryWrapper<User>().eq(User::getGradeId, id));
        Long clazzRefs = clazzMapper.selectCount(new LambdaQueryWrapper<Clazz>().eq(Clazz::getGradeId, id));
        long refs = (userRefs == null ? 0 : userRefs) + (clazzRefs == null ? 0 : clazzRefs);
        if (refs > 0) {
            throw new IllegalArgumentException(
                    "该年级仍被 " + refs + " 个用户 / 教学班引用，无法删除（可改为「停用」）");
        }
        gradeMapper.deleteById(id);
    }

    // ------------------------------------------------------------------
    // 供实名 / 教学班复用
    // ------------------------------------------------------------------

    /**
     * 校验年级存在且启用，返回其 id；未启用 / 不存在抛 400。
     *
     * @param gradeId 年级 id（为 null 时返回 null，表示不设置年级）
     */
    public Long requireEnabledId(Long gradeId) {
        if (gradeId == null) {
            return null;
        }
        Grade g = gradeMapper.selectById(gradeId);
        if (g == null) {
            throw new IllegalArgumentException("年级不存在: id=" + gradeId);
        }
        if (!Boolean.TRUE.equals(g.getEnabled())) {
            throw new IllegalArgumentException("该年级已停用: " + g.getName());
        }
        return g.getId();
    }

    /** 年级所属校区 id（找不到返回 null）。供教学班创建 / 校验校区归属用。 */
    public Long campusIdOf(Long gradeId) {
        if (gradeId == null) {
            return null;
        }
        Grade g = gradeMapper.selectById(gradeId);
        return g == null ? null : g.getCampusId();
    }

    /** 年级名（找不到返回 null）。 */
    public String nameOf(Long gradeId) {
        if (gradeId == null) {
            return null;
        }
        Grade g = gradeMapper.selectById(gradeId);
        return g == null ? null : g.getName();
    }

    /**
     * 按名称查<b>启用中</b>的年级 id（名称先 trim；找不到 / 名称为空 → null）。
     *
     * <p>供批量导入 / 管理员添加用户时把「年级文本」匹配成 {@code grade_id} 使用：
     * 匹配不上返回 null（调用方按「忽略该字段」处理，不整行失败）。</p>
     */
    public Long findEnabledIdByName(String name) {
        return findEnabledIdByName(name, null);
    }

    public Long findEnabledIdByName(String name, Long campusId) {
        if (name == null) {
            return null;
        }
        String v = name.trim();
        if (v.isEmpty()) {
            return null;
        }
        Grade g = gradeMapper.selectOne(new LambdaQueryWrapper<Grade>()
                .eq(Grade::getName, v)
                .eq(campusId != null, Grade::getCampusId, campusId)
                .eq(Grade::getEnabled, true)
                .orderByAsc(Grade::getId)
                .last("LIMIT 1"));
        return g == null ? null : g.getId();
    }

    // ------------------------------------------------------------------
    // 内部
    // ------------------------------------------------------------------

    /** 写入目标校区：传了校区按可选校验；没传用本人校区；档位不足 -> 403。 */
    private Long resolveWriteCampus(CurrentUser cu, Long requested) {
        Long own = campusScope.campusIdOf(cu);
        Long target = requested != null ? requested : own;
        if (target == null) {
            throw new IllegalArgumentException("请选择校区");
        }
        if (!campusScope.canCross(cu, PermKeys.GRADE_MANAGE_SCHOOL) && !target.equals(own)) {
            throw new AccessDeniedException("无权操作其他校区的年级");
        }
        return campusService.requireEnabledId(target);
    }

    private void assertSameCampus(CurrentUser cu, Grade g) {
        if (campusScope.canCross(cu, PermKeys.GRADE_MANAGE_SCHOOL)) {
            return;
        }
        Long own = campusScope.campusIdOf(cu);
        if (own == null || !own.equals(g.getCampusId())) {
            throw new AccessDeniedException("无权操作其他校区的年级");
        }
    }

    private boolean existsName(String name, Long excludeId, Long campusId) {
        LambdaQueryWrapper<Grade> qw = new LambdaQueryWrapper<Grade>().eq(Grade::getName, name);
        if (campusId != null) {
            qw.eq(Grade::getCampusId, campusId);
        }
        if (excludeId != null) {
            qw.ne(Grade::getId, excludeId);
        }
        Long c = gradeMapper.selectCount(qw);
        return c != null && c > 0;
    }

    private String normalizeName(String name, boolean required) {
        String v = name == null ? "" : name.trim();
        if (v.isEmpty()) {
            if (required) {
                throw new IllegalArgumentException("年级名不能为空");
            }
            return null;
        }
        if (v.length() > MAX_NAME_LEN) {
            throw new IllegalArgumentException("年级名不能超过 " + MAX_NAME_LEN + " 个字符");
        }
        return v;
    }

    private List<GradeVO> toVOs(List<Grade> list) {
        List<GradeVO> out = new ArrayList<>(list.size());
        for (Grade g : list) {
            out.add(toVO(g));
        }
        return out;
    }

    private GradeVO toVO(Grade g) {
        GradeVO vo = new GradeVO();
        vo.setId(g.getId());
        vo.setCampusId(g.getCampusId());
        vo.setCampusName(campusService.nameOf(g.getCampusId()));
        vo.setName(g.getName());
        vo.setSort(g.getSort());
        vo.setEnabled(g.getEnabled());
        vo.setCreatedAt(g.getCreatedAt());
        vo.setUpdatedAt(g.getUpdatedAt());
        return vo;
    }
}
