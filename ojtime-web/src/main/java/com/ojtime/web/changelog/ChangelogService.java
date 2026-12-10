package com.ojtime.web.changelog;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.ojtime.web.audit.Audit;
import com.ojtime.web.audit.AuditContext;
import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.changelog.dto.ChangelogUpsertRequest;
import com.ojtime.web.changelog.dto.ChangelogVO;
import com.ojtime.web.changelog.entity.Changelog;
import com.ojtime.web.changelog.mapper.ChangelogMapper;
import com.ojtime.web.common.ResourceNotFoundException;
import com.ojtime.web.limit.ContentLimitService;
import com.ojtime.web.limit.LimitSettings;
import com.ojtime.web.record.entity.User;
import com.ojtime.web.record.mapper.UserMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 更新日志服务：
 *
 * <ul>
 *   <li>列表：登录可见，按 releasedAt DESC、id DESC 排序；</li>
 *   <li>增删改：仅管理员（system.changelog）。</li>
 * </ul>
 */
@Service
public class ChangelogService {

    private static final int MAX_VERSION_LENGTH = 32;
    private static final int MAX_NOTE_LENGTH = 255;
    private static final int MAX_ITEMS_LENGTH = 30000;

    private final ChangelogMapper changelogMapper;
    private final UserMapper userMapper;

    public ChangelogService(ChangelogMapper changelogMapper, UserMapper userMapper) {
        this.changelogMapper = changelogMapper;
        this.userMapper = userMapper;
    }

    // ------------------------------------------------------------------
    // 读（登录可见）
    // ------------------------------------------------------------------

    /** 列表：按 releasedAt DESC、id DESC 排序；登录可见。 */
    public List<ChangelogVO> listAll() {
        AuthUtils.requireUser();
        LambdaQueryWrapper<Changelog> qw = new LambdaQueryWrapper<>();
        qw.orderByDesc(Changelog::getReleasedAt).orderByDesc(Changelog::getId);
        return toVOList(changelogMapper.selectList(qw));
    }

    // ------------------------------------------------------------------
    // 管理写
    // ------------------------------------------------------------------

    /** 创建（system.changelog）。 */
    @Audit(action = "changelog.create", targetType = "changelog")
    @Transactional
    public ChangelogVO create(ChangelogUpsertRequest req) {
        requireManage();
        CurrentUser cu = AuthUtils.requireUser();

        Changelog c = new Changelog();
        c.setVersion(requireVersion(req == null ? null : req.getVersion()));
        c.setReleasedAt(req != null && req.getReleasedAt() != null ? req.getReleasedAt() : LocalDate.now());
        c.setItems(requireItems(req == null ? null : req.getItems()));
        c.setNote(normalizeNote(req == null ? null : req.getNote()));
        c.setCreatedBy(cu.id());
        changelogMapper.insert(c);
        return toVO(changelogMapper.selectById(c.getId()));
    }

    /** 更新（system.changelog）；字段全可选。 */
    @Audit(action = "changelog.update", targetType = "changelog", idArg = 0)
    @Transactional
    public ChangelogVO update(Long id, ChangelogUpsertRequest req) {
        requireManage();
        Changelog c = changelogMapper.selectById(id);
        if (c == null) {
            throw new ResourceNotFoundException("更新日志不存在: id=" + id);
        }
        AuditContext.before(c);
        if (req.getVersion() != null) {
            c.setVersion(requireVersion(req.getVersion()));
        }
        if (req.getReleasedAt() != null) {
            c.setReleasedAt(req.getReleasedAt());
        }
        if (req.getItems() != null) {
            c.setItems(requireItems(req.getItems()));
        }
        if (req.getNote() != null) {
            c.setNote(normalizeNote(req.getNote()));
        }
        c.setUpdatedAt(OffsetDateTime.now());
        changelogMapper.updateById(c);
        return toVO(changelogMapper.selectById(id));
    }

    /** 删除（system.changelog）。 */
    @Audit(action = "changelog.delete", targetType = "changelog", idArg = 0)
    @Transactional
    public void delete(Long id) {
        requireManage();
        Changelog c = changelogMapper.selectById(id);
        if (c == null) {
            throw new ResourceNotFoundException("更新日志不存在: id=" + id);
        }
        AuditContext.before(c);
        changelogMapper.deleteById(id);
    }

    // ------------------------------------------------------------------
    // 内部
    // ------------------------------------------------------------------

    private void requireManage() {
        PermissionService.require(PermKeys.SYSTEM_CHANGELOG, "仅管理员可管理更新日志");
    }

    private static String requireVersion(String raw) {
        String v = trim(raw);
        if (v.isEmpty()) {
            throw new IllegalArgumentException("版本号不能为空");
        }
        if (v.length() > MAX_VERSION_LENGTH) {
            throw new IllegalArgumentException("版本号不能超过 " + MAX_VERSION_LENGTH + " 字符");
        }
        return v;
    }

    private static String requireItems(String raw) {
        String items = raw == null ? "" : raw.trim();
        if (items.isEmpty()) {
            throw new IllegalArgumentException("改动要点不能为空");
        }
        ContentLimitService.check(LimitSettings.ANNOUNCEMENT_CONTENT, items);
        if (items.length() > MAX_ITEMS_LENGTH) {
            throw new IllegalArgumentException("改动要点不能超过 " + MAX_ITEMS_LENGTH + " 字符");
        }
        return items;
    }

    private static String normalizeNote(String raw) {
        String note = trim(raw);
        if (note.isEmpty()) {
            return null;
        }
        if (note.length() > MAX_NOTE_LENGTH) {
            throw new IllegalArgumentException("备注不能超过 " + MAX_NOTE_LENGTH + " 字符");
        }
        return note;
    }

    private static String trim(String s) {
        return s == null ? "" : s.trim();
    }

    private List<ChangelogVO> toVOList(List<Changelog> list) {
        if (list.isEmpty()) {
            return new ArrayList<>();
        }
        // 批量查创建人用户名，避免 N+1
        List<Long> userIds = list.stream()
                .map(Changelog::getCreatedBy)
                .filter(java.util.Objects::nonNull)
                .distinct()
                .collect(Collectors.toList());
        Map<Long, String> nameMap = new HashMap<>();
        if (!userIds.isEmpty()) {
            for (User u : userMapper.selectBatchIds(userIds)) {
                nameMap.put(u.getId(), u.getUsername());
            }
        }
        List<ChangelogVO> items = new ArrayList<>(list.size());
        for (Changelog c : list) {
            ChangelogVO vo = toVO(c);
            vo.setCreatedByName(nameMap.get(c.getCreatedBy()));
            items.add(vo);
        }
        return items;
    }

    private static ChangelogVO toVO(Changelog c) {
        ChangelogVO vo = new ChangelogVO();
        vo.setId(c.getId());
        vo.setVersion(c.getVersion());
        vo.setReleasedAt(c.getReleasedAt());
        vo.setItems(c.getItems());
        vo.setNote(c.getNote());
        vo.setCreatedBy(c.getCreatedBy());
        vo.setCreatedAt(c.getCreatedAt());
        vo.setUpdatedAt(c.getUpdatedAt());
        return vo;
    }
}
