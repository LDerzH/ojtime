package com.ojtime.web.campus;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.ojtime.web.audit.Audit;
import com.ojtime.web.audit.AuditContext;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.campus.dto.CampusUpsertRequest;
import com.ojtime.web.campus.dto.CampusVO;
import com.ojtime.web.campus.entity.Campus;
import com.ojtime.web.campus.mapper.CampusMapper;
import com.ojtime.web.clazz.entity.Clazz;
import com.ojtime.web.clazz.mapper.ClazzMapper;
import com.ojtime.web.common.ResourceNotFoundException;
import com.ojtime.web.grade.entity.Grade;
import com.ojtime.web.grade.mapper.GradeMapper;
import com.ojtime.web.record.entity.User;
import com.ojtime.web.record.mapper.UserMapper;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 校区服务（多校区改造 P1，2026-12-25）。
 *
 * <ul>
 *   <li>读启用项（下拉用）：任意登录用户可读（{@link #listEnabled()}）。</li>
 *   <li>读全部 / 增删改：需权限点 {@link PermKeys#CAMPUS_MANAGE}（admin / owner）。</li>
 *   <li>删除：仍被年级 / 教学班 / 用户引用时拒绝，提示改用「停用」。</li>
 * </ul>
 */
@Service
public class CampusService {

    private static final int MAX_NAME_LEN = 64;
    private static final int MAX_CODE_LEN = 32;
    private static final int MAX_OIER_SCHOOLS_LEN = 2000;

    private final CampusMapper campusMapper;
    private final GradeMapper gradeMapper;
    private final ClazzMapper clazzMapper;
    private final UserMapper userMapper;
    private final ApplicationEventPublisher events;

    public CampusService(CampusMapper campusMapper,
                         GradeMapper gradeMapper,
                         ClazzMapper clazzMapper,
                         UserMapper userMapper,
                         ApplicationEventPublisher events) {
        this.campusMapper = campusMapper;
        this.gradeMapper = gradeMapper;
        this.clazzMapper = clazzMapper;
        this.userMapper = userMapper;
        this.events = events;
    }

    // ------------------------------------------------------------------
    // 读
    // ------------------------------------------------------------------

    /** 启用中的校区（下拉用；任意登录用户）。 */
    public List<CampusVO> listEnabled() {
        List<Campus> list = campusMapper.selectList(new LambdaQueryWrapper<Campus>()
                .eq(Campus::getEnabled, true)
                .orderByAsc(Campus::getSort)
                .orderByAsc(Campus::getId));
        return toVOs(list);
    }

    /** 全部校区（管理页用；需 campus.manage）。 */
    public List<CampusVO> listAll() {
        PermissionService.require(PermKeys.CAMPUS_MANAGE, "无权限管理校区");
        List<Campus> list = campusMapper.selectList(new LambdaQueryWrapper<Campus>()
                .orderByAsc(Campus::getSort)
                .orderByAsc(Campus::getId));
        return toVOs(list);
    }

    /** 取校区实体；不存在抛 404。 */
    public Campus requireEntity(Long id) {
        if (id == null) {
            throw new IllegalArgumentException("校区 id 不能为空");
        }
        Campus c = campusMapper.selectById(id);
        if (c == null) {
            throw new ResourceNotFoundException("校区不存在: id=" + id);
        }
        return c;
    }

    /** 校验校区存在且启用，返回 id（写入前的通用校验）。 */
    public Long requireEnabledId(Long id) {
        Campus c = requireEntity(id);
        if (!Boolean.TRUE.equals(c.getEnabled())) {
            throw new IllegalArgumentException("校区已停用: " + c.getName());
        }
        return c.getId();
    }

    /** 校区名（找不到返回 null）。 */
    public String nameOf(Long id) {
        if (id == null) {
            return null;
        }
        Campus c = campusMapper.selectById(id);
        return c == null ? null : c.getName();
    }

    /**
     * 按校区名查<b>启用中</b>的校区 id（供批量导入匹配；找不到 / 为空 → null）。
     */
    public Long findEnabledIdByName(String name) {
        if (name == null) {
            return null;
        }
        String v = name.trim();
        if (v.isEmpty()) {
            return null;
        }
        Campus c = campusMapper.selectOne(new LambdaQueryWrapper<Campus>()
                .eq(Campus::getName, v)
                .eq(Campus::getEnabled, true)
                .orderByAsc(Campus::getId)
                .last("LIMIT 1"));
        return c == null ? null : c.getId();
    }

    // ------------------------------------------------------------------
    // 写
    // ------------------------------------------------------------------

    @Audit(action = "campus.create", targetType = "campus")
    @Transactional
    public CampusVO create(CampusUpsertRequest req) {
        PermissionService.require(PermKeys.CAMPUS_MANAGE, "无权限管理校区");
        if (req == null) {
            throw new IllegalArgumentException("请求体不能为空");
        }
        String name = normalizeName(req.getName(), true);
        if (existsName(name, null)) {
            throw new IllegalArgumentException("校区已存在: " + name);
        }
        Campus c = new Campus();
        c.setName(name);
        c.setCode(normalizeCode(req.getCode()));
        c.setSort(req.getSort() == null ? 0 : req.getSort());
        c.setEnabled(req.getEnabled() == null || req.getEnabled());
        c.setOierSchools(normalizeOierSchools(req.getOierSchools()));
        c.setCreatedAt(OffsetDateTime.now());
        c.setUpdatedAt(OffsetDateTime.now());
        campusMapper.insert(c);
        // 多校区改造 R6：新建校区时复制一份默认年级模板（否则新校区建不了班）
        seedDefaultGrades(c);
        events.publishEvent(new CampusOierSchoolsChangedEvent(c.getId()));
        return toVO(c);
    }

    @Audit(action = "campus.update", targetType = "campus", idArg = 0)
    @Transactional
    public CampusVO update(Long id, CampusUpsertRequest req) {
        PermissionService.require(PermKeys.CAMPUS_MANAGE, "无权限管理校区");
        Campus c = requireEntity(id);
        AuditContext.before(c);
        if (req == null) {
            throw new IllegalArgumentException("请求体不能为空");
        }
        if (req.getName() != null) {
            String name = normalizeName(req.getName(), true);
            if (existsName(name, id)) {
                throw new IllegalArgumentException("校区已存在: " + name);
            }
            c.setName(name);
        }
        if (req.getCode() != null) {
            c.setCode(normalizeCode(req.getCode()));
        }
        if (req.getSort() != null) {
            c.setSort(req.getSort());
        }
        if (req.getEnabled() != null) {
            c.setEnabled(req.getEnabled());
        }
        if (req.getOierSchools() != null) {
            c.setOierSchools(normalizeOierSchools(req.getOierSchools()));
        }
        c.setUpdatedAt(OffsetDateTime.now());
        campusMapper.updateById(c);
        events.publishEvent(new CampusOierSchoolsChangedEvent(c.getId()));
        return toVO(c);
    }

    @Audit(action = "campus.delete", targetType = "campus", idArg = 0)
    @Transactional
    public void delete(Long id) {
        PermissionService.require(PermKeys.CAMPUS_MANAGE, "无权限管理校区");
        Campus c = requireEntity(id);
        long grades = countOf(gradeMapper.selectCount(new LambdaQueryWrapper<Grade>().eq(Grade::getCampusId, id)));
        long classes = countOf(clazzMapper.selectCount(new LambdaQueryWrapper<Clazz>()
                .eq(Clazz::getCampusId, id).eq(Clazz::getDeleted, false)));
        long users = countOf(userMapper.selectCount(new LambdaQueryWrapper<User>().eq(User::getCampusId, id)));
        if (grades + classes + users > 0) {
            throw new IllegalArgumentException("该校区下仍有年级(" + grades + ") / 教学班(" + classes
                    + ") / 用户(" + users + ")，无法删除，请改用「停用」");
        }
        AuditContext.before(c);
        campusMapper.deleteById(id);
    }

    // ------------------------------------------------------------------
    // 内部
    // ------------------------------------------------------------------

    /**
     * 新校区默认年级模板：小学 → 初一 → 初二 → 初三 → 高一 → 高二 → 高三，
     * sort 10..70 递增（= 升一档方向），全部启用；建完后校区管理员可自行改名/停用/删除。
     */
    private void seedDefaultGrades(Campus c) {
        String[] names = {"小学", "初一", "初二", "初三", "高一", "高二", "高三"};
        for (int i = 0; i < names.length; i++) {
            Grade g = new Grade();
            g.setCampusId(c.getId());
            g.setName(names[i]);
            g.setSort((i + 1) * 10);
            g.setEnabled(true);
            g.setCreatedAt(OffsetDateTime.now());
            g.setUpdatedAt(OffsetDateTime.now());
            gradeMapper.insert(g);
        }
    }

    private static long countOf(Long v) {
        return v == null ? 0L : v;
    }

    private boolean existsName(String name, Long excludeId) {
        LambdaQueryWrapper<Campus> qw = new LambdaQueryWrapper<Campus>().eq(Campus::getName, name);
        if (excludeId != null) {
            qw.ne(Campus::getId, excludeId);
        }
        Long c = campusMapper.selectCount(qw);
        return c != null && c > 0;
    }

    private String normalizeName(String name, boolean required) {
        String v = name == null ? "" : name.trim();
        if (v.isEmpty()) {
            if (required) {
                throw new IllegalArgumentException("校区名不能为空");
            }
            return null;
        }
        if (v.length() > MAX_NAME_LEN) {
            throw new IllegalArgumentException("校区名不能超过 " + MAX_NAME_LEN + " 个字符");
        }
        return v;
    }

    private String normalizeCode(String code) {
        String v = code == null ? "" : code.trim();
        if (v.isEmpty()) {
            return null;
        }
        if (v.length() > MAX_CODE_LEN) {
            throw new IllegalArgumentException("校区代号不能超过 " + MAX_CODE_LEN + " 个字符");
        }
        return v;
    }

    private List<CampusVO> toVOs(List<Campus> list) {
        List<CampusVO> out = new ArrayList<>(list.size());
        for (Campus c : list) {
            out.add(toVO(c));
        }
        return out;
    }

    public static List<String> parseOierSchools(String raw) {
        if (raw == null || raw.isBlank()) {
            return List.of();
        }
        Set<String> unique = new LinkedHashSet<>();
        for (String part : raw.split("\\r?\\n|[,，;；]")) {
            String s = part.trim();
            if (!s.isEmpty()) {
                unique.add(s);
            }
        }
        return List.copyOf(unique);
    }

    private String normalizeOierSchools(String raw) {
        String joined = String.join("\n", parseOierSchools(raw));
        if (joined.length() > MAX_OIER_SCHOOLS_LEN) {
            throw new IllegalArgumentException("OIerDb 匹配校名总长度不能超过 " + MAX_OIER_SCHOOLS_LEN + " 个字符");
        }
        return joined;
    }

    private CampusVO toVO(Campus c) {
        CampusVO vo = new CampusVO();
        vo.setId(c.getId());
        vo.setName(c.getName());
        vo.setCode(c.getCode());
        vo.setSort(c.getSort());
        vo.setEnabled(c.getEnabled());
        vo.setOierSchools(c.getOierSchools() == null ? "" : c.getOierSchools());
        vo.setCreatedAt(c.getCreatedAt());
        vo.setUpdatedAt(c.getUpdatedAt());
        return vo;
    }
}
